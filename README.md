# CI/CD Platform — Jenkins + ArgoCD + Kubernetes

Monorepo containing two Spring Boot microservices (**dealer-service**, **inventory-service**) and the complete CI/CD platform used to build, test, and deploy them. Jenkins handles the CI pipeline; ArgoCD owns the deployment side using GitOps.

Built to replace a fully manual, ticket-driven deployment process that took 45–60 minutes end-to-end and had no automated quality gate or rollback story.

---

## Table of Contents

1. [Background and Problem Statement](#1-background-and-problem-statement)
2. [Architecture Overview](#2-architecture-overview)
3. [Repository Layout](#3-repository-layout)
4. [Service Reference](#4-service-reference)
5. [Running Locally](#5-running-locally)
6. [First-Time GitHub Setup](#6-first-time-github-setup)
7. [Kubernetes Cluster Preparation](#7-kubernetes-cluster-preparation)
8. [Jenkins Setup](#8-jenkins-setup)
9. [SonarQube Setup](#9-sonarqube-setup)
10. [Docker Hub Setup](#10-docker-hub-setup)
11. [ArgoCD Setup](#11-argocd-setup)
12. [How the CI Pipeline Works](#12-how-the-ci-pipeline-works)
13. [How the GitOps Deployment Works](#13-how-the-gitops-deployment-works)
14. [Environment Promotion](#14-environment-promotion)
15. [Rollback Procedures](#15-rollback-procedures)
16. [Helm Chart Reference](#16-helm-chart-reference)
17. [Metrics and Outcomes](#17-metrics-and-outcomes)
18. [Troubleshooting](#18-troubleshooting)

---

## 1. Background and Problem Statement

The team was deploying two services — a dealer management API and a vehicle inventory API — to three environments (dev, QA, prod). The process was entirely manual:

- Developer finishes a feature, merges to main, raises a Jira ticket for infra team
- Infra engineer logs into the target server, downloads the JAR from Nexus, edits the systemd unit or Docker Compose file, restarts the service
- Deployment time: **45 to 60 minutes**, most of it waiting
- No automated tests ran before the artifact hit QA — broken builds reached QA regularly
- Rollback meant re-running the whole process with the previous artifact: **~2 hours on average**, longer when the on-call engineer needed to be paged
- Nothing tracked who deployed what or when — the only audit trail was a Jira ticket, which frequently didn't match what actually happened
- Config drift between environments was only discovered after incidents — **4–5 times a month**
- Because deploys were so painful, teams batched changes: **2–3 deploys a week** at most

The goal was to reduce deployment time below 10 minutes, make rollback a sub-2-minute operation, get to daily deploys, and make configuration drift structurally impossible rather than operationally avoided.

---

## 2. Architecture Overview

```
  Developer workstation
         |
         |  git push to main / feature branch
         |
         v
  ┌─────────────────────────────────────────────────────────────────┐
  │                     GitHub Repository                           │
  │                                                                 │
  │  services/dealer-service/Jenkinsfile  ──────────┐              │
  │  services/inventory-service/Jenkinsfile ─────── │ webhooks     │
  │  helm/dealer-service/values-dev.yaml  ◄──────── │ (updated     │
  │  helm/inventory-service/values-dev.yaml ◄─────  │  by CI)      │
  └──────────────────────────────────────────────── │ ─────────────┘
                                                    │
                         webhook on push            │
                                                    ▼
  ┌─────────────────────────────────────────────────────────────────┐
  │                 Jenkins  (runs inside Kubernetes)               │
  │                                                                 │
  │  Kubernetes Pod Agent — one ephemeral pod per build:           │
  │    container: maven:3.9.6-eclipse-temurin-17-alpine            │
  │    container: docker:24.0-dind  (privileged sidecar)           │
  │    container: mikefarah/yq:4.40.5                              │
  │                                                                 │
  │  Stage 1  Checkout        git rev-parse --short HEAD → tag     │
  │  Stage 2  Maven Build     mvn clean package -DskipTests        │
  │  Stage 3  Unit Tests      mvn test  + JUnit + JaCoCo           │
  │  Stage 4  SonarQube       mvn sonar:sonar + waitForQualityGate │
  │  Stage 5  Docker Build    docker build + push to DockerHub     │
  │  Stage 6  Helm Update     yq patch values-dev.yaml + git push  │
  └──────────────────────────────────┬──────────────────────────────┘
                                     │
               git commit: image.tag = <sha>
                                     │
                                     ▼
  ┌─────────────────────────────────────────────────────────────────┐
  │               ArgoCD  (runs in argocd namespace)                │
  │                                                                 │
  │  Polls repo every 3 min. Diffs desired (Git) vs live (cluster) │
  │                                                                 │
  │  dealer-service-dev   → ms-dev   automated  self-heal ON       │
  │  dealer-service-qa    → ms-qa    automated  self-heal ON       │
  │  dealer-service-prod  → ms-prod  MANUAL     self-heal OFF      │
  │                                                                 │
  │  inventory-service-dev  → ms-dev   automated  self-heal ON     │
  │  inventory-service-qa   → ms-qa    automated  self-heal ON     │
  │  inventory-service-prod → ms-prod  MANUAL     self-heal OFF    │
  └───────────────────────────────┬─────────────────────────────────┘
                                  │
           helm template rendered + kubectl apply
                                  │
          ┌───────────────────────┼───────────────────────┐
          ▼                       ▼                       ▼
  ┌──────────────┐       ┌──────────────┐       ┌──────────────┐
  │   ms-dev     │       │   ms-qa      │       │  ms-prod     │
  │              │       │              │       │              │
  │  1 replica   │       │  2 replicas  │       │  3 replicas  │
  │  DEBUG logs  │       │  INFO logs   │       │  WARN logs   │
  │  100m CPU    │       │  200m CPU    │       │  250m CPU    │
  │  HPA off     │       │  HPA 2–3     │       │  HPA 3–5     │
  └──────────────┘       └──────────────┘       └──────────────┘
```

**Key design principle:** Jenkins does not touch the cluster. It only pushes a Git commit. ArgoCD is the only actor that applies changes to Kubernetes. This means the Git repository is the authoritative record of what is deployed where — no more "what version is actually running in QA?"

---

## 3. Repository Layout

```
jenkins-argocd-k8s-demo/
│
├── services/
│   ├── dealer-service/
│   │   ├── src/
│   │   │   ├── main/java/com/demo/dealer/
│   │   │   │   ├── DealerServiceApplication.java
│   │   │   │   ├── controller/DealerController.java
│   │   │   │   ├── service/DealerService.java
│   │   │   │   ├── repository/DealerRepository.java
│   │   │   │   ├── model/Dealer.java
│   │   │   │   └── config/DataInitializer.java
│   │   │   ├── main/resources/application.properties
│   │   │   └── test/java/com/demo/dealer/
│   │   │       ├── DealerServiceTest.java       (unit — Mockito)
│   │   │       ├── DealerControllerTest.java    (slice — MockMvc)
│   │   │       └── DealerIntegrationTest.java   (full context)
│   │   ├── pom.xml
│   │   ├── Dockerfile
│   │   └── Jenkinsfile
│   │
│   └── inventory-service/
│       ├── src/  (mirrors dealer-service structure)
│       ├── pom.xml
│       ├── Dockerfile
│       └── Jenkinsfile
│
├── helm/
│   ├── dealer-service/
│   │   ├── Chart.yaml
│   │   ├── values.yaml             (shared defaults)
│   │   ├── values-dev.yaml         (overrides for ms-dev)
│   │   ├── values-qa.yaml          (overrides for ms-qa)
│   │   ├── values-prod.yaml        (overrides for ms-prod)
│   │   └── templates/
│   │       ├── _helpers.tpl
│   │       ├── deployment.yaml
│   │       ├── service.yaml
│   │       ├── ingress.yaml
│   │       ├── hpa.yaml
│   │       ├── configmap.yaml
│   │       └── serviceaccount.yaml
│   └── inventory-service/          (identical structure)
│
├── argocd/
│   ├── dealer-service-dev.yaml
│   ├── dealer-service-qa.yaml
│   ├── dealer-service-prod.yaml
│   ├── inventory-service-dev.yaml
│   ├── inventory-service-qa.yaml
│   └── inventory-service-prod.yaml
│
├── jenkins/
│   └── shared-library/
│       └── vars/
│           ├── dockerBuildPush.groovy
│           ├── updateHelmValues.groovy
│           ├── sonarAnalysis.groovy
│           └── notifySlack.groovy
│
├── docs/
│   └── architecture.md     (detailed ADRs for every design decision)
│
├── .gitignore
└── README.md
```

---

## 4. Service Reference

### dealer-service — port 8081

Manages dealer records. H2 in-memory DB, seeded with 5 sample dealers on first startup (non-test profile).

| Method | Path | Description |
|--------|------|-------------|
| GET | `/dealers` | List all dealers. Filter by `?region=NORTH\|SOUTH\|EAST\|WEST` |
| GET | `/dealers/{id}` | Get a single dealer. Returns 404 if not found |
| POST | `/dealers` | Create a dealer. Returns 409 if email already exists |
| GET | `/actuator/health` | Liveness + readiness health |
| GET | `/actuator/info` | App version and name |

**Domain model**
```
Dealer {
  id           Long      (auto-generated)
  name         String    (required)
  city         String    (required)
  region       String    (required)
  contactEmail String    (required, must be valid email, unique)
}
```

### inventory-service — port 8082

Manages vehicle inventory per dealer. H2 in-memory DB, seeded with 8 sample vehicles.

| Method | Path | Description |
|--------|------|-------------|
| GET | `/inventory` | List all. Filter by `?dealerId=1` or `?availableOnly=true` |
| GET | `/inventory/{id}` | Get a single vehicle. Returns 404 if not found |
| POST | `/inventory` | Add a vehicle. Stock defaults to 0 if omitted |
| GET | `/actuator/health` | Health |

**Domain model**
```
Vehicle {
  id       Long     (auto-generated)
  dealerId Long     (required — references a dealer)
  model    String   (required)
  variant  String   (required)
  stock    Integer  (required, >= 0)
}
```

---

## 5. Running Locally

### Prerequisites

| Tool | Minimum version | Check |
|------|----------------|-------|
| Java | 17 | `java -version` |
| Maven | 3.9 | `mvn -version` |
| Docker | 24 | `docker version` |
| kubectl | 1.28 | `kubectl version --client` |
| helm | 3.14 | `helm version` |
| argocd CLI | 2.10 | `argocd version --client` |
| yq | 4.x (mikefarah) | `yq --version` |

### Start services

```bash
# dealer-service
cd services/dealer-service
mvn spring-boot:run

# inventory-service (open a second terminal)
cd services/inventory-service
mvn spring-boot:run
```

Both services use H2 in-memory databases. Data resets on restart. H2 web console is available at `http://localhost:8081/h2-console` (JDBC URL: `jdbc:h2:mem:dealerdb`).

### Run the test suite

```bash
# Run tests for both services
cd services/dealer-service && mvn test
cd services/inventory-service && mvn test

# Run with coverage report (output: target/site/jacoco/index.html)
mvn test jacoco:report
```

### Quick API smoke test

```bash
# ── dealer-service ───────────────────────────────────────────────

# Create a dealer
curl -s -X POST http://localhost:8081/dealers \
  -H 'Content-Type: application/json' \
  -d '{
    "name":         "Demo Dealer",
    "city":         "Austin",
    "region":       "SOUTH",
    "contactEmail": "demo@testdealer.com"
  }' | jq .

# List all dealers
curl -s http://localhost:8081/dealers | jq .

# Filter by region
curl -s 'http://localhost:8081/dealers?region=NORTH' | jq .

# Get a specific dealer
curl -s http://localhost:8081/dealers/1 | jq .

# ── inventory-service ─────────────────────────────────────────────

# Add inventory
curl -s -X POST http://localhost:8082/inventory \
  -H 'Content-Type: application/json' \
  -d '{
    "dealerId": 1,
    "model":    "Toyota Camry",
    "variant":  "XSE V6",
    "stock":    8
  }' | jq .

# List all inventory
curl -s http://localhost:8082/inventory | jq .

# Only in-stock vehicles
curl -s 'http://localhost:8082/inventory?availableOnly=true' | jq .

# Inventory for a specific dealer
curl -s 'http://localhost:8082/inventory?dealerId=1' | jq .
```

### Build and run Docker images locally

```bash
# dealer-service
cd services/dealer-service
mvn clean package -DskipTests
docker build -t dealer-service:local .
docker run --rm -p 8081:8081 dealer-service:local

# inventory-service
cd services/inventory-service
mvn clean package -DskipTests
docker build -t inventory-service:local .
docker run --rm -p 8082:8082 inventory-service:local

# Confirm health
curl http://localhost:8081/actuator/health
curl http://localhost:8082/actuator/health
```

---

## 6. First-Time GitHub Setup

### Replace the placeholder org name

Every file in this repo uses `naveenkumarsorout` as the GitHub username/org placeholder. Replace it with your actual GitHub username before doing anything else:

```bash
# macOS
find . -type f \
  ! -path './.git/*' \
  ! -path './target/*' \
  -exec grep -l 'naveenkumarsorout' {} \; \
  | xargs sed -i '' 's/naveenkumarsorout/YOUR_GITHUB_USERNAME/g'

# Linux
find . -type f \
  ! -path './.git/*' \
  ! -path './target/*' \
  -exec grep -l 'naveenkumarsorout' {} \; \
  | xargs sed -i 's/naveenkumarsorout/YOUR_GITHUB_USERNAME/g'

# Verify nothing is left
grep -r 'naveenkumarsorout' . --exclude-dir='.git' --exclude-dir='target'
```

### Create the GitHub repository

1. Go to github.com → New repository
2. Name: `jenkins-argocd-k8s-demo`
3. Visibility: Public (recruiters need to see it)
4. Do **not** initialise with README — this repo already has one

### Push the code

```bash
git remote add origin https://github.com/YOUR_GITHUB_USERNAME/jenkins-argocd-k8s-demo.git
git push -u origin main
```

### Configure the GitHub webhook for Jenkins

Once Jenkins is running (see section 8):

1. GitHub repo → Settings → Webhooks → Add webhook
2. Payload URL: `http://<jenkins-external-ip>/github-webhook/`
3. Content type: `application/json`
4. Select: "Just the push event"
5. Active: checked → Add webhook

The webhook fires on every push. Jenkins picks it up, checks which files changed, and runs the pipeline for the affected service.

### Create a GitHub Personal Access Token for Jenkins

Jenkins needs to push the image tag commit back to the repo (Stage 6). The token needs `repo` scope (read + write).

1. GitHub → Settings → Developer settings → Personal access tokens → Tokens (classic)
2. Generate new token (classic)
3. Scopes: `repo` (full)
4. Copy the token — you'll add it to Jenkins credentials in section 8

---

## 7. Kubernetes Cluster Preparation

These steps assume you have a running Kubernetes cluster (local: kind/minikube; cloud: EKS/GKE/AKS). `kubectl` must be configured and pointing at the right cluster before continuing.

### Create namespaces

```bash
kubectl create namespace ms-dev
kubectl create namespace ms-qa
kubectl create namespace ms-prod
kubectl create namespace jenkins
kubectl create namespace sonarqube
```

### (Optional) Install nginx ingress controller

The Helm charts use `ingressClassName: nginx`. If your cluster doesn't already have nginx ingress, install it:

```bash
helm repo add ingress-nginx https://kubernetes.github.io/ingress-nginx
helm repo update

helm upgrade --install ingress-nginx ingress-nginx/ingress-nginx \
  --namespace ingress-nginx \
  --create-namespace \
  --set controller.replicaCount=2
```

### (Optional) Create a PVC for Maven dependency cache

The Jenkins Kubernetes agent pod uses a PVC to cache Maven dependencies across builds. Without this, every build downloads the internet. Create it once:

```bash
kubectl apply -f - <<EOF
apiVersion: v1
kind: PersistentVolumeClaim
metadata:
  name: maven-repo-pvc
  namespace: jenkins
spec:
  accessModes:
    - ReadWriteOnce
  resources:
    requests:
      storage: 10Gi
EOF
```

---

## 8. Jenkins Setup

### Install Jenkins via Helm

```bash
helm repo add jenkins https://charts.jenkins.io
helm repo update

# Create a values override file
cat > jenkins-values.yaml <<'EOF'
controller:
  serviceType: LoadBalancer
  installPlugins:
    - kubernetes:4253.v7700d91739e5
    - workflow-aggregator:600.vb_57cdd26fdd7
    - git:5.4.1
    - github:1.39.0
    - sonar:2.17.2
    - docker-workflow:572.v950f58993843
    - jacoco:3.3.6
    - pipeline-utility-steps:2.16.2
    - credentials-binding:657.v2b_19db_7d6e6d
    - timestamper:1.26
  resources:
    requests:
      cpu: "500m"
      memory: "1Gi"
    limits:
      cpu: "2"
      memory: "4Gi"
  javaOpts: "-Xmx2g -Xms512m"
persistence:
  enabled: true
  size: 20Gi
agent:
  namespace: jenkins
EOF

helm upgrade --install jenkins jenkins/jenkins \
  --namespace jenkins \
  --values jenkins-values.yaml \
  --wait
```

Get the initial admin password:

```bash
kubectl exec --namespace jenkins -it svc/jenkins -c jenkins -- \
  cat /run/secrets/additional/chart-admin-password
```

Get the external IP:

```bash
kubectl get svc jenkins -n jenkins
# Use the EXTERNAL-IP in your browser: http://<EXTERNAL-IP>:8080
```

### Configure Jenkins credentials

Go to: **Manage Jenkins → Credentials → System → Global credentials → Add Credential**

Create these three credentials in order:

**1. DockerHub credentials**
- Kind: Username with password
- Username: your DockerHub username
- Password: your DockerHub password or access token
- ID: `dockerhub-credentials`
- Description: DockerHub push access

**2. GitHub credentials**
- Kind: Username with password
- Username: your GitHub username
- Password: the Personal Access Token you created in section 6
- ID: `github-credentials`
- Description: GitHub repo push access

**3. SonarQube token**
- Kind: Secret text
- Secret: the token from SonarQube (section 9)
- ID: `sonarqube-token`
- Description: SonarQube analysis token

### Configure SonarQube server in Jenkins

Go to: **Manage Jenkins → System → SonarQube servers**

- Name: `sonarqube-server` (must match exactly — the Jenkinsfile uses this name)
- Server URL: `http://sonarqube.sonarqube.svc.cluster.local:9000` (or external URL)
- Server authentication token: select the `sonarqube-token` credential

### Configure Kubernetes cloud for build agents

Go to: **Manage Jenkins → Clouds → New cloud → Kubernetes**

- Kubernetes URL: `https://kubernetes.default.svc` (Jenkins is in-cluster)
- Kubernetes namespace: `jenkins`
- Jenkins URL: `http://jenkins.jenkins.svc.cluster.local:8080`
- Jenkins tunnel: `jenkins-agent.jenkins.svc.cluster.local:50000`

Test the connection — it should show "Connection test successful".

### Register the shared library

The Jenkinsfiles use `@Library('cicd-shared-library')`. Register it:

Go to: **Manage Jenkins → System → Global Pipeline Libraries → Add**

- Name: `cicd-shared-library`
- Default version: `main`
- Retrieval method: Modern SCM → GitHub
- Repository URL: `https://github.com/YOUR_GITHUB_USERNAME/jenkins-argocd-k8s-demo`
- Library path: `jenkins/shared-library`

### Create pipeline jobs

For each service, create a multibranch pipeline:

1. New Item → Multibranch Pipeline
2. Name: `dealer-service` (or `inventory-service`)
3. Branch Sources → GitHub
4. Repository URL: your repo
5. Credentials: `github-credentials`
6. Build Configuration → Mode: by Jenkinsfile
7. Script Path: `services/dealer-service/Jenkinsfile` (adjust for inventory)
8. Scan Multibranch Pipeline Triggers → check "Periodically if not otherwise run" → 1 minute (fallback if webhook misses)

Click Save. Jenkins will scan the branches and run the first build automatically.

---

## 9. SonarQube Setup

### Install SonarQube via Helm

```bash
helm repo add sonarqube https://SonarSource.github.io/helm-chart-sonarqube
helm repo update

helm upgrade --install sonarqube sonarqube/sonarqube \
  --namespace sonarqube \
  --set service.type=ClusterIP \
  --set persistence.enabled=true \
  --set persistence.size=10Gi \
  --set resources.requests.memory=1Gi \
  --set resources.limits.memory=2Gi \
  --wait
```

SonarQube takes 2–3 minutes to become ready. Port-forward to configure it:

```bash
kubectl port-forward svc/sonarqube-sonarqube 9000:9000 -n sonarqube
# Access at http://localhost:9000
# Default login: admin / admin (you'll be prompted to change it)
```

### Create projects and quality gate

After logging in:

1. **Create project** → Manually
   - Project key: `dealer-service`
   - Project name: Dealer Service
   - Main branch: `main`

2. Create another project:
   - Project key: `inventory-service`
   - Project name: Inventory Service

3. **Generate analysis token** (used as `sonarqube-token` in Jenkins):
   - My Account → Security → Generate token
   - Type: Global Analysis Token
   - Name: `jenkins-analysis`
   - Copy the token and add it to Jenkins credentials now

4. **Configure quality gate** (Administration → Quality Gates):
   - The default Sonar way gate works. Optionally tighten it:
   - Coverage: > 80%
   - Duplicated Lines (%): < 3%
   - Reliability Rating: is A
   - Security Rating: is A

### Webhook from SonarQube back to Jenkins

SonarQube needs to notify Jenkins when analysis completes (the `waitForQualityGate` step blocks on this).

In SonarQube: Administration → Configuration → Webhooks → Create

- Name: Jenkins
- URL: `http://jenkins.jenkins.svc.cluster.local:8080/sonarqube-webhook/`
- Secret: (leave blank for internal cluster communication)

---

## 10. Docker Hub Setup

1. Create an account at hub.docker.com if you don't have one
2. Create two repositories (or leave them as auto-created on first push):
   - `YOUR_DOCKERHUB_USERNAME/dealer-service`
   - `YOUR_DOCKERHUB_USERNAME/inventory-service`
3. (Recommended) Create an Access Token instead of using your password:
   - Account Settings → Security → New Access Token
   - Description: jenkins-ci
   - Permissions: Read, Write, Delete
   - Copy the token and use it as the password in the `dockerhub-credentials` Jenkins credential

Update the image registry in the Jenkinsfile and values files to match your username:

```bash
# Already done if you ran the naveenkumarsorout replacement in section 6
# Double-check:
grep -r 'docker.io/' helm/ services/ --include='*.yaml' --include='Jenkinsfile'
```

---

## 11. ArgoCD Setup

### Install ArgoCD

```bash
kubectl create namespace argocd

kubectl apply -n argocd \
  -f https://raw.githubusercontent.com/argoproj/argo-cd/stable/manifests/install.yaml

# Wait for all pods to be running
kubectl wait --for=condition=available deployment --all -n argocd --timeout=300s
```

### Get initial admin password

```bash
argocd admin initial-password -n argocd
```

### Expose the ArgoCD UI

```bash
# Port-forward for initial setup (or patch to LoadBalancer for permanent access)
kubectl port-forward svc/argocd-server -n argocd 8080:443

# Access at https://localhost:8080
# Login: admin / <password from above>
```

To make it permanently accessible:

```bash
kubectl patch svc argocd-server -n argocd \
  -p '{"spec": {"type": "LoadBalancer"}}'

kubectl get svc argocd-server -n argocd
# Use EXTERNAL-IP to access the UI
```

### Log in via CLI

```bash
argocd login <ARGOCD_EXTERNAL_IP> \
  --username admin \
  --password <initial-password> \
  --insecure   # remove this flag if you have TLS configured

# Change the default password
argocd account update-password
```

### Connect ArgoCD to the GitHub repository

```bash
argocd repo add https://github.com/YOUR_GITHUB_USERNAME/jenkins-argocd-k8s-demo.git \
  --username YOUR_GITHUB_USERNAME \
  --password YOUR_GITHUB_PAT
```

For a public repo you can skip credentials. For a private repo the PAT is required.

### Create the AppProject

The AppProject restricts which repos and namespaces ArgoCD applications can target. Apply it before the Application manifests:

```bash
kubectl apply -f - <<EOF
apiVersion: argoproj.io/v1alpha1
kind: AppProject
metadata:
  name: microservices
  namespace: argocd
spec:
  description: Dealer and inventory microservices
  sourceRepos:
    - 'https://github.com/YOUR_GITHUB_USERNAME/*'
  destinations:
    - namespace: 'ms-dev'
      server: https://kubernetes.default.svc
    - namespace: 'ms-qa'
      server: https://kubernetes.default.svc
    - namespace: 'ms-prod'
      server: https://kubernetes.default.svc
  clusterResourceWhitelist:
    - group: ''
      kind: Namespace
  namespaceResourceWhitelist:
    - group: apps
      kind: Deployment
    - group: autoscaling
      kind: HorizontalPodAutoscaler
    - group: networking.k8s.io
      kind: Ingress
    - group: ''
      kind: Service
    - group: ''
      kind: ConfigMap
    - group: ''
      kind: ServiceAccount
EOF
```

### Apply the ArgoCD Application manifests

```bash
# Update the repoURL in the manifests to your username (already done if section 6 was run)
grep 'repoURL' argocd/*.yaml

# Apply all six applications
kubectl apply -f argocd/

# Confirm they appear in ArgoCD
argocd app list
```

Expected output:

```
NAME                      CLUSTER                         NAMESPACE  PROJECT        STATUS     HEALTH
dealer-service-dev        https://kubernetes.default.svc  ms-dev     microservices  Synced     Healthy
dealer-service-qa         https://kubernetes.default.svc  ms-qa      microservices  Synced     Healthy
dealer-service-prod       https://kubernetes.default.svc  ms-prod    microservices  OutOfSync  -
inventory-service-dev     https://kubernetes.default.svc  ms-dev     microservices  Synced     Healthy
inventory-service-qa      https://kubernetes.default.svc  ms-qa      microservices  Synced     Healthy
inventory-service-prod    https://kubernetes.default.svc  ms-prod    microservices  OutOfSync  -
```

Dev and QA sync automatically. Prod shows `OutOfSync` until manually triggered.

---

## 12. How the CI Pipeline Works

Each service has a `Jenkinsfile` at `services/<service>/Jenkinsfile`. The pipeline uses a Kubernetes pod agent — Jenkins spins up an ephemeral pod for every build, runs all stages inside it, then deletes it. The pod has three containers: `maven`, `docker` (DinD), and `yq`.

### Stage 1 — Checkout

```groovy
checkout scm
env.GIT_COMMIT_SHORT = sh(script: "git rev-parse --short HEAD", returnStdout: true).trim()
env.IMAGE_TAG = env.GIT_COMMIT_SHORT
```

The short commit SHA (e.g. `a3f9c12`) becomes the Docker image tag for this build. Every image tag is directly traceable to the exact commit that produced it. If you need to know what code is running in an environment, check `values-<env>.yaml` and look up that SHA in Git.

### Stage 2 — Maven Build

```bash
mvn clean package -DskipTests -B -q
```

Compiles and packages the service into a fat JAR. Tests are skipped here intentionally so that build failures and test failures appear as separate stage failures in Jenkins rather than a single undifferentiated failure. The `-B` flag (batch mode) removes interactive prompts; `-q` reduces noise.

### Stage 3 — Unit Tests

```bash
mvn test -B
```

Runs three layers of tests:

- **Unit tests** (`DealerServiceTest`) — Mockito, no Spring context, fast
- **Slice tests** (`DealerControllerTest`) — `@WebMvcTest`, only the web layer loads, MockMvc
- **Integration tests** (`DealerIntegrationTest`) — full `@SpringBootTest`, real H2, real HTTP through MockMvc

JUnit XML results are published with the `junit` step so Jenkins shows a test trend. JaCoCo generates `target/site/jacoco/jacoco.xml` which feeds SonarQube coverage in the next stage.

### Stage 4 — SonarQube Analysis

```bash
mvn sonar:sonar \
  -Dsonar.projectKey=dealer-service \
  -Dsonar.host.url=${SONAR_HOST_URL} \
  -Dsonar.token=${SONAR_TOKEN} \
  -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml
```

The `withSonarQubeEnv('sonarqube-server')` block injects `SONAR_HOST_URL` from the Jenkins server configuration. After analysis is submitted, `waitForQualityGate abortPipeline: true` polls the SonarQube webhook callback for up to 5 minutes. If the quality gate fails (coverage below threshold, critical issues found), the pipeline aborts here — the image is never built and nothing is deployed.

### Stage 5 — Docker Build and Push

```bash
docker build \
  --label "git.commit=<sha>" \
  --label "build.number=<n>" \
  -t docker.io/YOUR_USERNAME/dealer-service:<sha> \
  -t docker.io/YOUR_USERNAME/dealer-service:latest \
  .

docker push docker.io/YOUR_USERNAME/dealer-service:<sha>
docker push docker.io/YOUR_USERNAME/dealer-service:latest
```

Two tags are pushed: the immutable SHA tag and `latest`. Deployments always use the SHA tag — `latest` is only there for local developer convenience and should never be used in a values file.

The Dockerfile runs as a non-root user (`appuser`, UID 1000) with `readOnlyRootFilesystem`. A `/tmp` emptyDir is mounted at runtime for anything that needs temporary write access.

### Stage 6 — Update Helm Values

```bash
yq e '.image.tag = "<sha>"' -i helm/dealer-service/values-dev.yaml

git config user.email "jenkins-bot@demo.internal"
git config user.name "Jenkins CI"
git add helm/dealer-service/values-dev.yaml
git commit -m "ci(dealer-service): update image tag to <sha> [skip ci]"
git push
```

`yq` (the mikefarah variant, not the Python one) edits the YAML file in-place. The `[skip ci]` suffix in the commit message tells Jenkins to ignore this commit when scanning for builds — without it you'd get an infinite loop.

Once this commit lands in GitHub, ArgoCD detects it within its 3-minute polling interval. It renders the Helm chart with the updated values file, diffs the result against the live cluster state, and syncs automatically (for dev and QA).

---

## 13. How the GitOps Deployment Works

### The core idea

After the CI pipeline finishes, Jenkins has no further involvement in the deployment. ArgoCD watches the repository and is the only component that applies changes to the cluster. This means:

- The Git repository is always the source of truth for what should be deployed
- Any manual `kubectl` change to the cluster will be detected as drift and either auto-corrected (dev/qa) or surfaced as an alert (prod)
- Every change to a running environment is a Git commit — who, when, what is always traceable

### Sync modes

**dev and qa — automated with self-heal**

```yaml
syncPolicy:
  automated:
    prune: true
    selfHeal: true
```

ArgoCD syncs within ~3 minutes of any commit that changes the Helm chart or values files for that environment. If someone manually edits a resource in the cluster, ArgoCD reverts it on the next sync cycle. `prune: true` means resources that are removed from the chart are also deleted from the cluster.

**prod — manual**

No `automated` block in `dealer-service-prod.yaml` or `inventory-service-prod.yaml`. ArgoCD will show the app as `OutOfSync` when `values-prod.yaml` changes, but it will not sync until a human explicitly triggers it.

### Verify what ArgoCD is tracking

```bash
# High-level status of all apps
argocd app list

# Detailed status of one app
argocd app get dealer-service-dev

# See the exact diff before syncing prod
argocd app diff dealer-service-prod

# Get events (useful for debugging sync failures)
argocd app events dealer-service-dev
```

---

## 14. Environment Promotion

### Dev → QA promotion

After a feature is deployed to dev and smoke tests pass, promote the same image tag to QA by updating its values file:

```bash
# Find the current dev image tag
grep 'tag:' helm/dealer-service/values-dev.yaml

# Update QA to the same tag
yq e '.image.tag = "a3f9c12"' -i helm/dealer-service/values-qa.yaml

git add helm/dealer-service/values-qa.yaml
git commit -m "chore(dealer-service): promote a3f9c12 to qa"
git push origin main
```

ArgoCD detects the commit and syncs `dealer-service-qa` automatically. Monitor it:

```bash
argocd app get dealer-service-qa --watch
kubectl rollout status deployment/dealer-service -n ms-qa
```

### QA → Prod promotion

Prod promotion requires an additional manual approval step after updating the values file.

```bash
# Update prod values file (usually done via a PR for audit purposes)
yq e '.image.tag = "a3f9c12"' -i helm/dealer-service/values-prod.yaml

git add helm/dealer-service/values-prod.yaml
git commit -m "chore(dealer-service): promote a3f9c12 to prod"
git push origin main
```

ArgoCD now shows `dealer-service-prod` as `OutOfSync`. Review the diff, then sync:

```bash
# Review what will change
argocd app diff dealer-service-prod

# Sync (--prune removes stale resources)
argocd app sync dealer-service-prod --prune

# Watch the rollout
kubectl rollout status deployment/dealer-service -n ms-prod

# Confirm pods are healthy
kubectl get pods -n ms-prod
```

---

## 15. Rollback Procedures

### Option 1 — Git revert (preferred in all cases)

Reverting creates a new commit that undoes the previous one. History is preserved; the change is auditable.

```bash
# Find the commit that updated the image tag
git log --oneline helm/dealer-service/values-prod.yaml

# Revert it
git revert <commit-hash> --no-edit
git push origin main

# For dev/qa: ArgoCD syncs automatically within 3 minutes
# For prod: manually trigger sync after reviewing the diff
argocd app diff dealer-service-prod
argocd app sync dealer-service-prod --prune

# Watch the rollout complete
kubectl rollout status deployment/dealer-service -n ms-prod
```

### Option 2 — ArgoCD history rollback (emergency, faster)

Use this when you need to roll back immediately without touching Git. Note: this creates divergence between Git and the cluster, which ArgoCD will flag. Clean up the values file in Git afterwards.

```bash
# List sync history
argocd app history dealer-service-prod

# Roll back to a specific revision
argocd app rollback dealer-service-prod <REVISION_ID>

# Monitor
kubectl rollout status deployment/dealer-service -n ms-prod
kubectl get pods -n ms-prod
```

After the immediate situation is resolved, update `values-prod.yaml` in Git to match what is running, so ArgoCD no longer shows drift.

### Option 3 — kubectl rollout undo (last resort)

```bash
kubectl rollout undo deployment/dealer-service -n ms-prod
kubectl rollout status deployment/dealer-service -n ms-prod
```

This rolls back the Deployment directly in Kubernetes. ArgoCD will detect the drift and revert it on the next sync unless you immediately update `values-prod.yaml` in Git to match.

---

## 16. Helm Chart Reference

Both services share an identical chart structure. The charts are intentionally straightforward with no optional sub-charts or external dependencies.

### Deployment configuration

```yaml
strategy:
  type: RollingUpdate
  rollingUpdate:
    maxSurge: 1        # one extra pod during rollout
    maxUnavailable: 0  # no pods taken down until replacement is ready
```

This means during a deployment there is always at least one pod serving traffic. With 2 replicas you briefly have 3 during the rollout window.

### Resource limits

| Environment | CPU request | CPU limit | Memory request | Memory limit |
|-------------|------------|-----------|----------------|--------------|
| dev | 100m | 250m | 128Mi | 256Mi |
| qa | 200m | 500m | 256Mi | 512Mi |
| prod | 250m | 500m | 256Mi | 512Mi |

### HPA configuration

```yaml
autoscaling:
  enabled: true      # false in dev
  minReplicas: 2
  maxReplicas: 5
  targetCPUUtilizationPercentage: 70
  targetMemoryUtilizationPercentage: 80
```

HPA is disabled in dev to reduce resource consumption on small clusters.

### Health probes

Both services expose Spring Boot Actuator health endpoints. The probes are configured with an intentional 20–30 second initial delay to give the JVM time to start before the kubelet starts checking.

```yaml
livenessProbe:
  httpGet:
    path: /actuator/health/liveness
    port: 8081
  initialDelaySeconds: 30
  periodSeconds: 10
  failureThreshold: 3   # pod restarted after 3 consecutive failures

readinessProbe:
  httpGet:
    path: /actuator/health/readiness
    port: 8081
  initialDelaySeconds: 20
  periodSeconds: 5
  failureThreshold: 3   # pod removed from service endpoints after 3 failures
```

### Validating the charts locally

```bash
# Lint both charts
helm lint helm/dealer-service
helm lint helm/inventory-service

# Dry-run render for dev
helm template dealer-service-dev helm/dealer-service \
  -f helm/dealer-service/values.yaml \
  -f helm/dealer-service/values-dev.yaml \
  --namespace ms-dev

# Dry-run render for prod
helm template dealer-service-prod helm/dealer-service \
  -f helm/dealer-service/values.yaml \
  -f helm/dealer-service/values-prod.yaml \
  --namespace ms-prod
```

If `helm lint` reports errors, fix them before pushing — ArgoCD will fail to sync with malformed templates.

---

## 17. Metrics and Outcomes

| Metric | Before | After | How |
|--------|--------|-------|-----|
| Deployment time (merge to live in dev) | 45–60 min | **~8 min** | Jenkins pipeline runs in parallel stages; no waiting for human tickets |
| Rollback time | ~2 hours | **~2 min** | `git revert` + ArgoCD sync vs. manual re-deployment |
| Deploy frequency | 2–3× per week | **Daily (sometimes multiple per day)** | Low-friction automated pipeline removes the deployment cost barrier |
| Drift incidents between environments | 4–5 per month | **0** | ArgoCD selfHeal continuously reconciles dev and QA to Git state |
| Broken builds reaching QA | Frequent | **None** | SonarQube quality gate blocks the pipeline before image is built |
| Deployment audit trail | None | **Full Git history** | Every deployment is a traceable Git commit with author and timestamp |

---

## 18. Troubleshooting

### Jenkins pod agent does not start

Check if the Jenkins service account has permission to create pods in the `jenkins` namespace:

```bash
kubectl auth can-i create pods -n jenkins --as=system:serviceaccount:jenkins:jenkins
```

If it returns `no`, create the necessary ClusterRoleBinding:

```bash
kubectl create clusterrolebinding jenkins-admin \
  --clusterrole=cluster-admin \
  --serviceaccount=jenkins:jenkins
```

For production use, scope this down to only the permissions Jenkins actually needs rather than `cluster-admin`.

### SonarQube quality gate times out in the pipeline

The `waitForQualityGate` step waits for SonarQube to call back on the Jenkins webhook. If this times out:

1. Verify the webhook URL in SonarQube reaches Jenkins (`Administration → Webhooks → Last delivery`)
2. Check network policy — the SonarQube pod needs to reach the Jenkins service
3. Confirm the project key in the `mvn sonar:sonar` command matches the project key in SonarQube exactly (case-sensitive)

### ArgoCD app stuck in `Progressing`

```bash
argocd app get dealer-service-dev
kubectl describe deployment dealer-service -n ms-dev
kubectl get events -n ms-dev --sort-by='.lastTimestamp'
```

Common causes:
- Image pull failing (wrong tag, DockerHub rate limit, wrong credentials)
- Readiness probe failing (check pod logs: `kubectl logs -n ms-dev deploy/dealer-service`)
- Insufficient cluster resources — HPA or Deployment can't schedule new pods

### Helm chart renders but ArgoCD shows diff on every sync

Usually caused by values that Helm renders differently on each call (random IDs, timestamps). Check if the `checksum/config` annotation in the Deployment is the culprit — if the ConfigMap hasn't changed but the hash is different, there may be ordering instability in the ConfigMap data map. Use `helm template` locally to compare two renders.

### `git push` in Stage 6 fails with authentication error

The GitHub PAT stored in `github-credentials` may have expired or been revoked. Regenerate it, update the credential in Jenkins, and re-run the build.

### Docker build fails with "Cannot connect to Docker daemon"

The Docker-in-Docker container requires the pod to be scheduled on a node where privileged containers are allowed. Check the PodSecurityPolicy or Pod Security Admission settings on the `jenkins` namespace:

```bash
kubectl get namespace jenkins -o yaml | grep -i security
```

### Services return 404 in the cluster

Verify the Ingress controller is running and that the host in `values-<env>.yaml` matches what you are using in the request. For local testing without DNS:

```bash
# Get the Ingress controller external IP
kubectl get svc -n ingress-nginx

# Test with the Host header
curl -H 'Host: dealer-dev.internal' http://<INGRESS_IP>/dealers
```

---

## Quick Reference — Useful Commands

```bash
# Watch live pod status across all service namespaces
kubectl get pods -n ms-dev -w
kubectl get pods -n ms-qa -w
kubectl get pods -n ms-prod -w

# Check image tag currently deployed
kubectl get deployment dealer-service -n ms-dev \
  -o jsonpath='{.spec.template.spec.containers[0].image}'

# ArgoCD app status summary
argocd app list

# Force ArgoCD to sync immediately (without waiting for 3-min poll)
argocd app sync dealer-service-dev

# Check HPA status
kubectl get hpa -n ms-prod

# Tail logs for a service
kubectl logs -f deploy/dealer-service -n ms-dev
kubectl logs -f deploy/inventory-service -n ms-qa

# Jenkins — get pod agent logs for a running build
kubectl get pods -n jenkins
kubectl logs <pod-name> -n jenkins -c maven

# Confirm image tags in values files
grep 'tag:' helm/dealer-service/values-*.yaml
grep 'tag:' helm/inventory-service/values-*.yaml
```
