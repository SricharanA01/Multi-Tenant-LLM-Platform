# Google Cloud deployment

This deployment target packages the React dashboard into the Spring Boot JAR and runs both on Cloud Run. The existing local Docker Compose setup is unchanged. The cloud path uses private-IP Cloud SQL for PostgreSQL, Memorystore for Redis, Artifact Registry, Secret Manager, and Cloud Logging. This is an IAM-protected demo deployment, not a public production SaaS.

## Architecture

```mermaid
flowchart LR
  U[Authenticated developer] --> IAM[Cloud Run IAM]
  IAM --> RUN[Cloud Run: Spring Boot + React]
  RUN -->|Direct VPC egress| SQL[(Private Cloud SQL PostgreSQL)]
  RUN -->|Direct VPC egress| REDIS[(Memorystore Redis)]
  SM[Secret Manager] --> RUN
  AR[Artifact Registry] --> RUN
  RUN --> LOG[Cloud Logging]
```

## Prerequisites

Use a billing-enabled sandbox GCP project and an account authorized to create resources and deploy Cloud Run. Cloud SQL and Memorystore incur charges even when Cloud Run scales to zero. Do not run these steps against production data.

1. Enable the Cloud Run, Cloud Build, Artifact Registry, Compute Engine, Service Networking, Cloud SQL Admin, Memorystore, and Secret Manager APIs.
2. Create a regional VPC subnet (at least /26) and set up private services access. Create a PostgreSQL 16 Cloud SQL instance with private IP only, encrypted connections required, a database named `llm`, and a dedicated username `llm`. Grant that user the schema privileges needed by the application's startup SQL. Keep its password in Secret Manager.
3. Create a Memorystore for Redis instance on the same VPC, with Redis AUTH enabled. The demo configuration expects a non-TLS Redis endpoint restricted to a dedicated private network. Redis AUTH alone does not encrypt traffic; for production, enable TLS and configure the client trust chain before use.
4. Create a regional Docker Artifact Registry repository. Give the Cloud Build build identity permission to push to that repository.
5. Create a dedicated Cloud Run runtime service account, and grant it Secret Manager Secret Accessor on only the five secrets below. Grant the deployer permission to act as that service account; retain Cloud Run Invoker only for your intended users. Do not grant allUsers.
6. Create the following Secret Manager secrets, each with an enabled version 1:
   - `llm-db-password`: the dedicated database user's password.
   - `llm-redis-password`: the Redis AUTH string.
   - `llm-demo-key-a`, `llm-demo-key-b`, `llm-demo-member-key`: independently generated high-entropy keys (for example, use a password manager). Do not reuse the local example keys.

Use the Google Cloud console or your organization's approved provisioning tooling for infrastructure and secret creation. Avoid putting secret values in shell history, source control, or Terraform state.

## Deploy

From the repository root:

```bash
export PROJECT_ID=your-sandbox-project
export REGION=us-central1
export NETWORK=llm-vpc
export SUBNET=llm-run-subnet
export SQL_INSTANCE=llm-postgres
export REDIS_INSTANCE=llm-redis
export ARTIFACT_REPO=llm-images
export SERVICE_ACCOUNT=llm-runtime@$PROJECT_ID.iam.gserviceaccount.com
bash deploy/gcp/deploy.sh
```

The script checks that PostgreSQL has a private address and that the configured secret versions are enabled, builds the root Dockerfile with Cloud Build, pushes the image, and deploys an authenticated Cloud Run service with Direct VPC egress. PostgreSQL transport uses SSL; its server identity is not verified by this demo's `sslmode=require`. For production, configure a verified database certificate or an authenticated Cloud SQL connector. The connection pool is limited to eight per instance, and the service caps instance count at three. Cloud Run captures stdout/stderr and request logs in Cloud Logging.

## Verify after deployment

```bash
URL="$(gcloud run services describe tenant-llm --region "$REGION" --project "$PROJECT_ID" --format='value(status.url)')"
TOKEN="$(gcloud auth print-identity-token)"
curl --fail -H "Authorization: Bearer $TOKEN" "$URL/actuator/health"
curl --fail -H "Authorization: Bearer $TOKEN" "$URL/"
```

For tenant API verification, the Cloud Run IAM token and the application's tenant API key must be separate headers:

```bash
read -rsp 'Tenant API key: ' TENANT_KEY; echo
curl --fail \
  -H "X-Serverless-Authorization: Bearer $TOKEN" \
  -H "Authorization: Bearer $TENANT_KEY" \
  "$URL/api/me"
unset TENANT_KEY TOKEN
```

The caller must have Cloud Run Invoker permission. For the browser dashboard, run `gcloud run services proxy tenant-llm --region "$REGION" --project "$PROJECT_ID"` and open the printed localhost URL. Check whether your proxy version preserves the app's Authorization header; if not, use the separate-header API flow above. Verify both tenant accounts cannot access one another's history, repeated prompts produce cache hits, and quota violations return 429. Use synthetic prompts only; the demo returns a deterministic response unless a real provider is separately configured.

```bash
gcloud run services logs read tenant-llm --region "$REGION" --project "$PROJECT_ID" --limit 50
```

## Cleanup

Delete the Cloud Run service when finished, and remove sandbox-only Cloud SQL, Memorystore, secret versions, and Artifact Registry images/repository through the console when no longer needed. Review the billing console to confirm resources have stopped accruing charges. Deleting only Cloud Run does not stop database or Redis charges.

## Status and limitations

The repository includes the cloud container and deployment automation. No GCP resources or live deployment have been provisioned or verified as part of this change. Runtime validation requires a billing-enabled project and correct IAM/network/secret setup. Do not claim production usage, cost savings, latency, uptime, or cloud benchmark results until measured. The local demo uses startup-seeded tenant keys; this is not a full SaaS identity or key rotation system.

Official references:
- https://cloud.google.com/run/docs/configuring/vpc-direct-vpc
- https://cloud.google.com/run/docs/configuring/services/secrets
- https://cloud.google.com/sql/docs/postgres/configure-private-ip
- https://cloud.google.com/memorystore/docs/redis/manage-redis-auth
