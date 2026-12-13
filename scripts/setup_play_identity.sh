#!/usr/bin/env bash
# Run with gcloud authenticated as an administrator of the Discuz Hub project.
set -euo pipefail
project=discuz-hub
number=$(gcloud projects describe "$project" --format='value(projectNumber)')
[[ "$number" =~ ^[0-9]+$ ]] || exit 1
account="discuzhub-play-release@$project.iam.gserviceaccount.com"
pool=github-hub-play
location=(--project "$project" --location global)
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com iamcredentials.googleapis.com sts.googleapis.com --project "$project"
if ! gcloud iam service-accounts describe "$account" --project "$project" >/dev/null 2>&1; then
  gcloud iam service-accounts create discuzhub-play-release --project "$project" --display-name='Discuz Hub Google Play releases'
fi
if ! gcloud iam workload-identity-pools describe "$pool" "${location[@]}" >/dev/null 2>&1; then
  gcloud iam workload-identity-pools create "$pool" "${location[@]}" --display-name='Discuz Hub GitHub releases'
fi
provider=("${location[@]}" --workload-identity-pool="$pool")
condition="attribute.repository_owner_id == '11661760' && attribute.repository_id == '229590290' && attribute.event_name == 'release' && attribute.ref.startsWith('refs/tags/v') && attribute.workflow_ref == 'kidozh/DiscuzHub/.github/workflows/android.yml@' + attribute.ref"
if gcloud iam workload-identity-pools providers describe github "${provider[@]}" >/dev/null 2>&1; then
  existing=$(gcloud iam workload-identity-pools providers describe github "${provider[@]}" --format='value(attributeCondition)')
  [[ "$existing" == "$condition" ]] || { echo 'Review existing provider condition before continuing.' >&2; exit 1; }
else
  gcloud iam workload-identity-pools providers create-oidc github "${provider[@]}" \
    --issuer-uri='https://token.actions.githubusercontent.com/' \
    --attribute-mapping='google.subject=assertion.sub,attribute.repository_id=assertion.repository_id,attribute.repository_owner_id=assertion.repository_owner_id,attribute.event_name=assertion.event_name,attribute.ref=assertion.ref,attribute.workflow_ref=assertion.workflow_ref' \
    --attribute-condition="$condition"
fi
gcloud iam service-accounts add-iam-policy-binding "$account" --project "$project" \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/projects/$number/locations/global/workloadIdentityPools/$pool/attribute.repository_id/229590290"
echo "PLAY_WORKLOAD_IDENTITY_PROVIDER=projects/$number/locations/global/workloadIdentityPools/$pool/providers/github"
echo "PLAY_SERVICE_ACCOUNT=$account"
