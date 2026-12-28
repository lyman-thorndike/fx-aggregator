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

## Running Terraform

`keycard.toml` here points `keycard run` at the markets zone's Google `admin` tier
(`lyman-thorndike/keycard`, `google.tf`), so Terraform gets a token for your own Google
account:

```sh
keycard run -- terraform plan -out=infra.plan
keycard run -- terraform apply infra.plan
```

Sign in to Keycard as someone in the markets zone's Google admins, and to Google with a
`lymanthorndike.co` account that has a role on the project. Keycard asks Google for an
online token with no refresh token, so expect to go through Google again about once an
hour.

The `admin` tier is needed: applying enables APIs and creates service accounts, the
workload identity pool and IAM bindings, which `edit` can't.

## What was set up by hand

Done once, outside Terraform, in this order:

1. `lyman-thorndike/keycard`: FX Aggregator Release (`fx_aggregator_release.tf`), the
   markets zone's Google tiers (`google.tf`) and sign-in through the organisation's
   built-in zone (`sign_in.tf`).
2. terraform-modules' Cloud Run module tagged `cloud-run-service/v0.1.0`.
3. The project moved from the Short Rib Labs organisation into the Lyman Thorndike one
   (`lymanthorndike.co`, Cloud Identity Free), so Lyman Thorndike accounts can use it.
4. The markets zone's Google OAuth client in this project, with redirect URI
   `https://jqp41bege1awcemf8tlvo5o97c.keycard.cloud/oauth/2/redirect`. Its consent
   screen is External, in Testing, with the people who use it as test users: Internal
   still pointed at Short Rib Labs after the move.
5. The Lyman Thorndike organisation enforces domain-restricted sharing
   (`iam.allowedPolicyMemberDomains`), which refuses `allUsers`. The project has an
   exception allowing all members (the Org Policy API is enabled for it), so the
   service can be public. The managed `iam.managed.allowedPolicyMembers` constraint
   could narrow that to the organisation plus `allUsers`.
6. The state bucket:
   `gcloud storage buckets create gs://lyman-thorndike-tfstate-fx-aggregator --project lyman-thorndike --location us-west1 --uniform-bucket-level-access`
7. `terraform.tfvars` from `terraform.tfvars.example`, filled in from Keycard's
   `fx_aggregator_release` output.
8. The repository variables: `terraform output repository_variables`, plus
   `KEYCARD_ISSUER` and `KEYCARD_RELEASE_CLIENT_ID` from the Keycard output.

The first apply starts the service on Google's sample image. `deploy.yml` deploys the
real one, and later applies leave the image alone.
