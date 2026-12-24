#!/usr/bin/env bash
set -euo pipefail

# Deploy to pre-provisioned resources, never create billable databases implicitly.
: "${PROJECT_ID:?Set PROJECT_ID}"
: "${REGION:?Set REGION}"
: "${NETWORK:?Set NETWORK}"
: "${SUBNET:?Set SUBNET}"
: "${SQL_INSTANCE:?Set SQL_INSTANCE}"
: "${REDIS_INSTANCE:?Set REDIS_INSTANCE}"
: "${ARTIFACT_REPO:?Set ARTIFACT_REPO}"
: "${SERVICE_ACCOUNT:?Set SERVICE_ACCOUNT (full email)}"

SERVICE="${SERVICE:-tenant-llm}"
DB_NAME="${DB_NAME:-llm}"
DB_USER="${DB_USER:-llm}"
SECRET_VERSION="${SECRET_VERSION:-1}"
IMAGE_TAG="${IMAGE_TAG:-$(date -u +%Y%m%d%H%M%S)}"

cd "$(dirname "$0")/../.."
SQL_IP="$(gcloud sql instances describe "$SQL_INSTANCE" --project "$PROJECT_ID" --format=json | python3 -c 'import json,sys; print(next((x["ipAddress"] for x in json.load(sys.stdin).get("ipAddresses",[]) if x["type"]=="PRIVATE"),""))')"
REDIS_HOST="$(gcloud redis instances describe "$REDIS_INSTANCE" --region "$REGION" --project "$PROJECT_ID" --format='value(host)')"
REDIS_PORT="$(gcloud redis instances describe "$REDIS_INSTANCE" --region "$REGION" --project "$PROJECT_ID" --format='value(port)')"
if [[ -z "$SQL_IP" || -z "$REDIS_HOST" || -z "$REDIS_PORT" ]]; then
    echo "Private database and Redis endpoints are required." >&2
    exit 1
fi
IMAGE="$REGION-docker.pkg.dev/$PROJECT_ID/$ARTIFACT_REPO/tenant-llm:$IMAGE_TAG"

# Fail before building if any required Secret Manager version is unavailable.
for secret in llm-db-password llm-redis-password llm-demo-key-a llm-demo-key-b llm-demo-member-key; do
    state="$(gcloud secrets versions describe "$SECRET_VERSION" --secret "$secret" --project "$PROJECT_ID" --format='value(state)')"
    [[ "$state" == "ENABLED" ]] || { echo "Secret version unavailable: $secret" >&2; exit 1; }
done

gcloud builds submit --project "$PROJECT_ID" --tag "$IMAGE" .

# Use IAM-authenticated ingress plus application tenant keys. No public access.
gcloud run deploy "$SERVICE" \
    --project "$PROJECT_ID" --region "$REGION" --image "$IMAGE" \
    --service-account "$SERVICE_ACCOUNT" \
    --no-allow-unauthenticated \
    --network "$NETWORK" --subnet "$SUBNET" --vpc-egress private-ranges-only \
    --port 8080 --cpu 1 --memory 1Gi --concurrency 16 --max-instances 3 \
    --timeout 60 \
    --set-env-vars "DATABASE_URL=jdbc:postgresql://$SQL_IP:5432/$DB_NAME?sslmode=require,DATABASE_USER=$DB_USER,REDIS_HOST=$REDIS_HOST,REDIS_PORT=$REDIS_PORT,DEMO_ENABLED=true,SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE=8" \
    --set-secrets "DATABASE_PASSWORD=llm-db-password:$SECRET_VERSION,SPRING_DATA_REDIS_PASSWORD=llm-redis-password:$SECRET_VERSION,DEMO_KEY_A=llm-demo-key-a:$SECRET_VERSION,DEMO_KEY_B=llm-demo-key-b:$SECRET_VERSION,DEMO_MEMBER_KEY=llm-demo-member-key:$SECRET_VERSION"

gcloud run services describe "$SERVICE" --project "$PROJECT_ID" --region "$REGION" --format='value(status.url)'
