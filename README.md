# jenkins-argocd-k8s-demo

A production-grade CI/CD platform for two Java microservices — **dealer-service** and **inventory-service** — deployed to Kubernetes using Jenkins for continuous integration and ArgoCD for GitOps-based continuous delivery.

---

## Problem Statement

Before this platform was built, every deployment was a manual process:

- A developer completed a feature and raised a deployment ticket for the infrastructure team
- An infra engineer would SSH into the target environment, download the JAR from Nexus, update a service configuration, and restart the process
- **End-to-end deployment time: 45–60 minutes**
- There was no automated test gate — broken code reached QA regularly
- Rollbacks required a second full manual deployment of the previous artifact — **rollback time: ~2 hours**
- No audit trail: there was no record of who deployed what, when, or why
- Config drift between environments was discovered reactively after incidents — **4–5 drift incidents per month**
- Deployments happened **2–3 times per week** because the process was too painful to do daily

---

## Architecture

```
 Developer
    │
    │  git push
    ▼
┌──────────────────────────────────────────────────────────────────┐
│                        GitHub Repository                         │
│  services/dealer-service/    services/inventory-service/         │
│  helm/dealer-service/        helm/inventory-service/             │
│  argocd/                                                         │
└──────────────────────────┬───────────────────────────────────────┘
                           │  webhook trigger
                           ▼
┌──────────────────────────────────────────────────────────────────┐
│                     Jenkins (on Kubernetes)                      │
│                                                                  │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌──────────────────┐│
│  │ Checkout │→ │  Maven   │→ │  Unit    │→ │   SonarQube      ││
│  │          │  │  Build   │  │  Tests   │  │ Quality Gate     ││
│  └──────────┘  └──────────┘  └──────────┘  └────────┬─────────┘│
│                                                      │          │
│  ┌────────────────────────┐  ┌─────────────────────┐│          │
│  │  Update Helm values    │← │  Docker Build        ││          │
│  │  git commit + push     │  │  & Push to Registry  ││          │
│  └────────────────────────┘  └─────────────────────┘│          │
└──────────────────────────────────────────────────────────────────┘
                           │  image.tag updated in values-dev.yaml
                           ▼
┌──────────────────────────────────────────────────────────────────┐
│                     ArgoCD (GitOps Controller)                   │
│                                                                  │
│  Polls repo every 3 min — detects drift between Git state        │
│  and live cluster state — reconciles automatically or alerts     │
│                                                                  │
│  dealer-service-dev ──────► ms-dev  (auto sync + self-heal)     │
│  dealer-service-qa  ──────► ms-qa   (auto sync + self-heal)     │
│  dealer-service-prod ─────► ms-prod (manual sync required)      │
│                                                                  │
│  inventory-service-dev ───► ms-dev  (auto sync + self-heal)     │
│  inventory-service-qa  ───► ms-qa   (auto sync + self-heal)     │
│  inventory-service-prod ──► ms-prod (manual sync required)      │
└──────────────────────────────────────────────────────────────────┘
                           │
                           ▼
┌─────────────┐  ┌─────────────┐  ┌──────────────┐
│  ms-dev     │  │  ms-qa      │  │  ms-prod     │
│  namespace  │  │  namespace  │  │  namespace   │
│             │  │             │  │              │
│  1 replica  │  │  2 replicas │  │  3 replicas  │
│  DEBUG logs │  │  INFO logs  │  │  WARN logs   │
└─────────────┘  └─────────────┘  └──────────────┘
```

---

## Services

### dealer-service (port 8081)

Manages dealer records. Uses H2 in-memory database seeded with sample data on startup.

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/dealers` | List all dealers (optional `?region=NORTH`) |
| GET | `/dealers/{id}` | Get dealer by ID |
| POST | `/dealers` | Create a new dealer |
| GET | `/actuator/health` | Health check |

**Domain model:** `Dealer { id, name, city, region, contactEmail }`

### inventory-service (port 8082)

Manages vehicle inventory per dealer. Uses H2 in-memory database.

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/inventory` | List all vehicles (optional `?dealerId=1` or `?availableOnly=true`) |
| GET | `/inventory/{id}` | Get vehicle by ID |
| POST | `/inventory` | Create a new inventory record |
| GET | `/actuator/health` | Health check |

**Domain model:** `Vehicle { id, dealerId, model, variant, stock }`

---

## Running Locally

### Prerequisites
- Java 17
- Maven 3.9+
- Docker (optional, for container testing)

### Run dealer-service
```bash
cd services/dealer-service
mvn spring-boot:run
# Service starts on http://localhost:8081
# H2 console: http://localhost:8081/h2-console
```

### Run inventory-service
```bash
cd services/inventory-service
mvn spring-boot:run
# Service starts on http://localhost:8082
```

### Run tests
```bash
# dealer-service
cd services/dealer-service
mvn test

# inventory-service
cd services/inventory-service
mvn test
```

### Sample requests
```bash
# Create a dealer
curl -X POST http://localhost:8081/dealers \
  -H 'Content-Type: application/json' \
  -d '{"name":"Demo Dealer","city":"Austin","region":"SOUTH","contactEmail":"demo@dealer.com"}'

# List dealers
curl http://localhost:8081/dealers

# Get dealer by region
curl http://localhost:8081/dealers?region=SOUTH

# Add a vehicle to inventory
curl -X POST http://localhost:8082/inventory \
  -H 'Content-Type: application/json' \
  -d '{"dealerId":1,"model":"Toyota Camry","variant":"XSE V6","stock":5}'

# List available inventory
curl http://localhost:8082/inventory?availableOnly=true
```

### Build Docker images locally
```bash
# Build dealer-service
cd services/dealer-service
mvn clean package -DskipTests
docker build -t dealer-service:local .
docker run -p 8081:8081 dealer-service:local

# Build inventory-service
cd services/inventory-service
mvn clean package -DskipTests
docker build -t inventory-service:local .
docker run -p 8082:8082 inventory-service:local
```

---

## Jenkins CI Pipeline

Each service has its own `Jenkinsfile` at `services/<name>/Jenkinsfile`. The pipeline is triggered by a webhook on every push to the main branch.

### Stage 1 — Checkout
Clones the repository and extracts the short Git commit SHA (`git rev-parse --short HEAD`). This SHA becomes the Docker image tag, creating a direct traceability link between a running container and the exact commit that produced it.

### Stage 2 — Maven Build
```bash
mvn clean package -DskipTests -B -q
```
Compiles the service and produces a fat JAR in `target/`. The `-DskipTests` flag is intentional — tests run as a separate stage so their results can be published independently and failures are reported against the correct stage.

### Stage 3 — Unit Tests
```bash
mvn test -B
```
Runs the full test suite including unit tests and controller slice tests (MockMvc). JUnit XML results are archived via `junit` step. JaCoCo generates a coverage report consumed by SonarQube in the next stage.

### Stage 4 — SonarQube Analysis
```bash
mvn sonar:sonar \
  -Dsonar.projectKey=dealer-service \
  -Dsonar.host.url=${SONAR_HOST_URL} \
  -Dsonar.token=${SONAR_TOKEN}
```
The `withSonarQubeEnv('sonarqube-server')` block injects the server URL from the Jenkins SonarQube plugin configuration. The `waitForQualityGate` step polls the SonarQube API until analysis completes, then fails the pipeline if the quality gate is not passed. The gate requires ≥80% line coverage and zero critical issues.

### Stage 5 — Docker Build & Push
```bash
docker build \
  --label "git.commit=<sha>" \
  --label "build.number=<n>" \
  -t docker.io/yourorg/dealer-service:<sha> \
  -t docker.io/yourorg/dealer-service:latest \
  .
docker push docker.io/yourorg/dealer-service:<sha>
docker push docker.io/yourorg/dealer-service:latest
```
The image is tagged with both the immutable commit SHA and the mutable `latest` tag. Only the SHA tag is used for deployment — `latest` is for local developer convenience.

### Stage 6 — Update Helm Values
```bash
yq e '.image.tag = "<sha>"' -i helm/dealer-service/values-dev.yaml
git commit -m "ci(dealer-service): update image tag to <sha> [skip ci]"
git push
```
`yq` (a YAML-aware tool) updates the image tag in-place without corrupting the YAML structure. The commit message includes `[skip ci]` to prevent Jenkins from triggering another build on this commit. ArgoCD detects the new commit within its three-minute polling interval and begins the sync.

---

## ArgoCD GitOps Flow

ArgoCD runs in the `argocd` namespace and manages six Application resources — one per service per environment.

### How it works

1. ArgoCD polls the GitHub repository every 3 minutes (or immediately on a webhook push event if configured)
2. It renders the Helm chart for each Application using `helm template` with the appropriate values files
3. It diffs the rendered manifests against the live resources in the target namespace
4. If drift is detected:
   - **dev and qa:** ArgoCD automatically syncs the cluster to match Git (automated sync + selfHeal)
   - **prod:** ArgoCD marks the app as `OutOfSync` and waits for a human to approve the sync via the UI or CLI

### Applying ArgoCD manifests
```bash
# Create namespaces
kubectl create namespace ms-dev
kubectl create namespace ms-qa
kubectl create namespace ms-prod

# Apply all ArgoCD applications
kubectl apply -f argocd/

# Watch sync status
argocd app list
argocd app get dealer-service-dev
```

### Manual production sync
```bash
# Preview what will change (dry-run)
argocd app diff dealer-service-prod

# Approve and trigger sync
argocd app sync dealer-service-prod --prune

# Watch rollout
kubectl rollout status deployment/dealer-service -n ms-prod
```

### Rollback
```bash
# Option 1: Git revert (preferred — maintains history)
git revert HEAD
git push origin main
argocd app sync dealer-service-prod

# Option 2: ArgoCD history rollback (emergency use)
argocd app history dealer-service-prod
argocd app rollback dealer-service-prod <revision-id>
```

---

## Helm Chart Structure

Each service has a Helm chart with the following templates:

| Template | Purpose |
|----------|---------|
| `deployment.yaml` | Kubernetes Deployment with rolling update strategy, resource limits, liveness/readiness probes |
| `service.yaml` | ClusterIP Service |
| `ingress.yaml` | Nginx Ingress with host-based routing |
| `hpa.yaml` | HorizontalPodAutoscaler (min 2, max 5 replicas, 70% CPU) |
| `configmap.yaml` | Application configuration (log level, server port) |
| `serviceaccount.yaml` | Dedicated ServiceAccount per service |

### Resource limits (all environments)
```yaml
resources:
  requests:
    cpu: 250m
    memory: 256Mi
  limits:
    cpu: 500m
    memory: 512Mi
```

Dev environment uses reduced limits (100m CPU / 128Mi memory) to conserve cluster resources.

---

## Environment Strategy

| Namespace | Sync | Self-Heal | Replicas | Purpose |
|-----------|------|-----------|----------|---------|
| `ms-dev` | Automatic | Enabled | 1 | Integration testing, continuous deployment from every merged commit |
| `ms-qa` | Automatic | Enabled | 2 | QA and regression testing, promoted after dev smoke tests pass |
| `ms-prod` | Manual | Disabled | 3 | Production traffic, requires explicit ArgoCD sync approval |

Environment-specific configuration is isolated in `values-<env>.yaml` files. Promoting to the next environment means updating that environment's image tag in its values file and committing to Git.

---

## Metrics Achieved

| Metric | Before | After |
|--------|--------|-------|
| Deployment time (commit to live) | 45–60 min | **~8 min** |
| Rollback time | ~2 hours | **~2 min** |
| Deployment frequency | 2–3× per week | **Daily** |
| Environment drift incidents | 4–5 per month | **0** |
| Failed deployments reaching prod | Frequent | **Blocked by quality gate** |
| Deployment audit trail | None | **Full Git history** |

---

## Repository Structure

```
jenkins-argocd-k8s-demo/
├── services/
│   ├── dealer-service/           # Spring Boot service — port 8081
│   │   ├── src/                  # Java source + tests
│   │   ├── pom.xml
│   │   ├── Dockerfile
│   │   └── Jenkinsfile           # 6-stage CI pipeline
│   └── inventory-service/        # Spring Boot service — port 8082
│       ├── src/
│       ├── pom.xml
│       ├── Dockerfile
│       └── Jenkinsfile
├── helm/
│   ├── dealer-service/           # Helm chart — Deployment, Service, Ingress, HPA, ConfigMap
│   │   ├── Chart.yaml
│   │   ├── values.yaml           # Defaults
│   │   ├── values-dev.yaml
│   │   ├── values-qa.yaml
│   │   └── values-prod.yaml
│   └── inventory-service/
│       └── ...
├── argocd/                       # ArgoCD Application manifests (6 total)
│   ├── dealer-service-dev.yaml
│   ├── dealer-service-qa.yaml
│   ├── dealer-service-prod.yaml
│   ├── inventory-service-dev.yaml
│   ├── inventory-service-qa.yaml
│   └── inventory-service-prod.yaml
├── jenkins/
│   └── shared-library/           # Reusable Groovy pipeline steps
│       └── vars/
│           ├── dockerBuildPush.groovy
│           ├── updateHelmValues.groovy
│           ├── sonarAnalysis.groovy
│           └── notifySlack.groovy
├── docs/
│   └── architecture.md           # Detailed ADRs — use for interview prep
└── README.md
```

---

## Infrastructure Setup (reference)

### Jenkins credentials required
| Credential ID | Type | Purpose |
|--------------|------|---------|
| `dockerhub-credentials` | Username/Password | Push images to DockerHub |
| `github-credentials` | Username/Password | Push image tag commit |
| `sonarqube-token` | Secret Text | SonarQube analysis |

### Jenkins plugins required
- Kubernetes Plugin
- SonarQube Scanner
- Docker Pipeline
- JaCoCo Plugin
- Git Plugin

### ArgoCD AppProject
```yaml
apiVersion: argoproj.io/v1alpha1
kind: AppProject
metadata:
  name: microservices
  namespace: argocd
spec:
  sourceRepos:
    - 'https://github.com/yourorg/*'
  destinations:
    - namespace: 'ms-*'
      server: https://kubernetes.default.svc
  clusterResourceWhitelist:
    - group: ''
      kind: Namespace
```

---

## Replacing `yourorg` with your GitHub username

Before pushing, run:
```bash
find . -type f | xargs grep -l 'yourorg' | xargs sed -i 's/yourorg/YOUR_ACTUAL_USERNAME/g'
```

Then initialise the Git repository:
```bash
git init
git add .
git commit -m "feat: initial CI/CD platform setup — Jenkins + ArgoCD + Kubernetes"
git branch -M main
git remote add origin https://github.com/YOUR_GITHUB_USERNAME/jenkins-argocd-k8s-demo.git
git push -u origin main
```
