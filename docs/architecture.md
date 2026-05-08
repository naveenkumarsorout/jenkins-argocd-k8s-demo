# Architecture Decision Record — CI/CD Platform Modernisation

## Context

Prior to this initiative the deployment process was entirely manual. A developer completed a feature, raised a ticket for the infrastructure team, and a team member would SSH into the target server, pull the latest JAR from Nexus, update a systemd unit file or a Docker Compose file, and restart the service. That process took between 45 and 60 minutes end-to-end, included no automated quality checks, and left no reproducible audit trail. Rollbacks required a second manual deployment of the previous artifact — averaging two hours when on-call time was included.

The goal was to reduce deployment time below 10 minutes, make rollbacks a one-command operation measured in seconds, and eliminate environment configuration drift entirely.

---

## Decision 1: Jenkins over GitHub Actions

**Decision:** Use Jenkins (running on Kubernetes via the kubernetes-plugin) as the CI engine rather than GitHub Actions or GitLab CI.

**Reasoning:**

The organisation runs workloads across an on-premise Kubernetes cluster and a private cloud. GitHub Actions hosted runners cannot reach internal services — SonarQube, the internal Nexus registry, or the in-cluster Kubernetes API — without VPN tunnels that introduce complexity and latency. Jenkins runs inside the same cluster as the workloads it builds, so network access is direct.

Jenkins also provides mature credential management through its credential store, the ability to gate deployments on manual approvals using `input` steps (critical for the production promotion gate), and a rich plugin ecosystem for JaCoCo, SonarQube quality gates, and Kubernetes-native build agents.

The kubernetes-plugin spins up a fresh Pod for every build. Each Pod contains a Maven container, a Docker-in-Docker sidecar, and a yq container. This gives us ephemeral, reproducible, and resource-isolated build environments at no extra infrastructure cost.

**Tradeoff accepted:** Jenkins requires more operational overhead than a managed CI service. This was acceptable given that the platform team already ran Jenkins for legacy pipelines and the incremental cost was low.

---

## Decision 2: ArgoCD for GitOps-based deployment rather than `helm upgrade` from the CI pipeline

**Decision:** The Jenkins pipeline does not call `helm upgrade` or `kubectl apply`. It updates image tags in the Git repository and exits. ArgoCD continuously reconciles the cluster state against the Git repository.

**Reasoning:**

Doing `helm upgrade` from a CI pipeline has a fundamental problem: the source of truth becomes the CI run, not the repository. If someone edits a ConfigMap directly in the cluster (via `kubectl edit`), the CI pipeline never detects the drift. The next deployment may or may not overwrite the change. There is no easy way to know what is actually running.

With GitOps, the repository is the sole source of truth. ArgoCD polls the repository every three minutes and diffs the desired state (Helm chart + values file) against the live cluster state. Any divergence — whether caused by a manual `kubectl` command, a node restart, or a failed deployment — is detected and can be automatically corrected (selfHeal: true on dev and QA) or surfaced as an alert (prod, where self-heal is disabled).

This also solves the audit trail problem entirely. Every change to the running state of the cluster is traceable to a Git commit with an author, timestamp, and message.

**Rollback mechanism:** Because every image tag update is a Git commit, rolling back means reverting that commit (`git revert`) or using ArgoCD's UI/CLI to sync to a previous revision. ArgoCD re-renders the Helm chart with the previous values file and applies the diff. The entire rollback — including readiness checks — completes in under two minutes.

---

## Decision 3: Separate values files per environment rather than a single values file with environment blocks

**Decision:** Each environment has its own `values-dev.yaml`, `values-qa.yaml`, and `values-prod.yaml` layered on top of a common `values.yaml`.

**Reasoning:**

A single values file with conditional blocks (e.g., `if .Values.env == "prod"`) couples all environments into one file and makes it impossible to promote a configuration change to QA without simultaneously changing the prod block. Separate files allow independent promotion: the Jenkins pipeline only updates `values-dev.yaml`. A separate manual step (or a promotion pipeline) updates `values-qa.yaml` with the same image tag after integration tests pass. An engineer reviews and updates `values-prod.yaml` as the final gate before ArgoCD syncs production.

This also gives different teams different ownership boundaries. The security team can own `values-prod.yaml` with a CODEOWNERS rule, while developers can merge changes to `values-dev.yaml` freely.

---

## Decision 4: Kubernetes HPA with a 70% CPU threshold

**Decision:** Horizontal Pod Autoscaler is configured with `minReplicas: 2`, `maxReplicas: 5`, and a CPU threshold of 70%.

**Reasoning:**

Two minimum replicas ensure high availability across node failures and rolling deployments — with a `maxUnavailable: 0` rolling update strategy, at least one pod is always serving traffic during a deployment. A 70% CPU threshold was chosen based on observed p95 CPU utilisation under load testing (the services hit ~55% at peak), giving a 15-point headroom before pods start saturating before the HPA fires. Pod anti-affinity rules spread replicas across Kubernetes nodes, preventing a single node failure from taking all pods offline.

---

## Decision 5: Docker-in-Docker for image builds rather than Kaniko

**Decision:** Use Docker-in-Docker (DinD) in a privileged sidecar container rather than Kaniko or Buildah.

**Reasoning:**

Kaniko was evaluated and rejected because the project uses multi-stage builds with layer caching that significantly reduce build times (from ~4 minutes to ~90 seconds after warmup). Kaniko's layer caching requires an external registry for the build cache, which added infrastructure dependency. DinD with a local Docker daemon provides native BuildKit layer caching within the agent Pod lifetime.

The privileged container requirement is mitigated by running Jenkins agent Pods in a dedicated `jenkins-agents` namespace with a restrictive PodSecurityPolicy that allows privileged containers only for Pods with the `jenkins-agent` label.

---

## Decision 6: SonarQube quality gate as a pipeline blocking stage

**Decision:** The pipeline halts at the SonarQube stage if the quality gate fails. The `waitForQualityGate` step blocks the pipeline for up to five minutes waiting for SonarQube to complete its analysis.

**Reasoning:**

Putting the quality gate in the pipeline rather than as a non-blocking informational step enforces the rule that code below a coverage threshold or with critical security hotspots cannot be deployed. The gate is configured at 80% line coverage minimum and zero critical/blocker issues. This was a direct response to a production incident where a null pointer exception that would have been caught by a unit test reached production.

---

## Environment Promotion Strategy

```
Developer push to feature branch
        |
        v
Jenkins CI pipeline (dealer-service or inventory-service)
  ├── Maven Build + Unit Tests
  ├── SonarQube quality gate
  ├── Docker image built and pushed to registry
  └── values-dev.yaml image.tag updated → Git commit

        |  (ArgoCD detects commit within 3 min)
        v
ms-dev namespace  ──── automated sync, self-heal ON
        |
        | (QA team triggers promotion pipeline or manual PR)
        v
values-qa.yaml image.tag updated → Git commit
        |
ms-qa namespace   ──── automated sync, self-heal ON
        |
        | (Release manager approves PR to values-prod.yaml)
        v
values-prod.yaml image.tag updated → Git commit
        |
ms-prod namespace ──── MANUAL sync required, self-heal OFF
                        (ArgoCD UI or CLI: argocd app sync dealer-service-prod)
```

The manual sync requirement on production is intentional. ArgoCD will show the prod app as "OutOfSync" once the values file is updated. The release manager verifies the diff in the ArgoCD UI (which shows exactly which fields will change) and triggers the sync. This provides a final human checkpoint without reintroducing a manual deployment process.

---

## How Rollback Works

1. **Identify the bad commit:** `git log --oneline helm/dealer-service/values-prod.yaml`
2. **Revert in Git:** `git revert <commit-hash>` — this produces a new commit, preserving history
3. **Push to main:** ArgoCD detects the new commit, shows prod as OutOfSync
4. **Trigger sync in ArgoCD:** The previous image tag is applied via a standard Helm upgrade
5. **Kubernetes rolling update:** New pods come up with the previous image, old pods are terminated only after readiness probe passes

Total elapsed time from detection to healthy pods: under 2 minutes, measured from the `git revert` command to all pods passing readiness checks.

Alternatively, ArgoCD's "History and Rollback" feature allows syncing to any previous revision directly from the UI without touching Git, useful for emergency hotfixes.

---

## Security Posture

- All secrets (DockerHub credentials, SonarQube token, GitHub PAT) are stored in the Jenkins credential store and injected as environment variables at runtime. They never appear in the Jenkinsfile or in Git.
- Container images run as non-root (UID 1000) with `readOnlyRootFilesystem: true` and all capabilities dropped.
- A `/tmp` emptyDir volume is mounted for processes that need write access to a temporary directory.
- ArgoCD uses a dedicated service account with RBAC scoped to the `ms-dev`, `ms-qa`, and `ms-prod` namespaces. It cannot modify the `argocd` or `kube-system` namespaces.
- The ArgoCD AppProject `microservices` restricts source repositories to `github.com/naveenkumarsorout/*` and destination clusters to `kubernetes.default.svc`, preventing exfiltration of cluster credentials to an attacker-controlled repository.
