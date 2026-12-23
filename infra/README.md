# infra

fx-aggregator's hosting in the `lyman-thorndike` Google Cloud project (`us-west1`), the
same project as secrets-platform:

- the Cloud Run service, from terraform-modules' `cloud-run-service` module: scales to
  zero, CPU billed only while serving, at most one instance, 512 MiB;
- the `services` Artifact Registry repository, which keeps the 20 most recent versions of
  each image and deletes others after a week;
- the `cloud-run-deployer` service account that publish and deploy act as, and the
  workload identity pool that lets Keycard's markets zone vouch for them.

The workflows hold no Google key. `publish.yml` and `deploy.yml` exchange their GitHub
OIDC token with the markets zone (application FX Aggregator Release, defined in
`lyman-thorndike/keycard`) for a token addressed to
`urn:lyman-thorndike:markets:resource:google:cloud-run`. Google's STS checks it against the
zone's keys, and the provider only accepts FX Aggregator Release as subject, so only
`main` can deploy.

## First-time setup

1. Apply `lyman-thorndike/keycard` with FX Aggregator Release, and note its
   `fx_aggregator_release` output.
2. Tag terraform-modules' merge of the Cloud Run module `cloud-run-service/v0.1.0`.
3. Create the state bucket:
   `gcloud storage buckets create gs://lyman-thorndike-tfstate-fx-aggregator --project lyman-thorndike --location us-west1 --uniform-bucket-level-access`
4. Copy `terraform.tfvars.example` to `terraform.tfvars` and fill in the issuer.
5. Apply with an admin token, for example
   `keycard run -- terraform init` and `keycard run -- terraform apply`
   (Google's `admin` tier: this creates IAM bindings and enables APIs).
6. Set the repository variables from `terraform output repository_variables`, plus
   `KEYCARD_ISSUER` and `KEYCARD_RELEASE_CLIENT_ID` from the Keycard output.

The first apply starts the service on Google's sample image. `deploy.yml` deploys the
real one, and later applies leave the image alone.
