# infra

fx-aggregator's Cloud Run service in the `lyman-thorndike` Google Cloud project
(`us-west1`), from terraform-modules' `cloud-run-service` module: scales to zero, CPU
billed only while serving, at most one instance, 512 MiB, and public.

Everything around it belongs to the platform team, in `lyman-thorndike/gcp-foundation`:

- `fx-aggregator-run`, the account the service runs as (no roles);
- `cloud-run-deployer`, which publish and deploy act as, and the workload identity pool
  and provider that let Keycard's markets zone vouch for them;
- the `services` image repository;
- the bucket this state lives in, and the project's APIs and organisation policy.

Changing who can deploy, or what they can do, is a change there, not here.

The workflows hold no Google key. `publish.yml` and `deploy.yml` exchange their GitHub
OIDC token with the markets zone (application FX Aggregator Release, defined in
`lyman-thorndike/keycard`) for a token addressed to
`urn:lyman-thorndike:markets:resource:google:cloud-run`. Google's STS checks it against the
zone's keys, and the provider only accepts FX Aggregator Release as subject, so only
`main` can deploy. The repository variables come from gcp-foundation's `fx_aggregator`
output.

## Running Terraform

Normally the `infra` workflow (`.github/workflows/infra.yml`) does it: a pull request
that changes `infra/` gets its plan as a comment, and merging to `main` applies. The plan
job acts as `fx-aggregator-plan` (read-only, plus the state lock) through Keycard's FX
Aggregator Infra Plan; the apply job as `fx-aggregator-infra` (Cloud Run only) through FX
Aggregator Infra, on `main` only. Its repository variables:

| Variable | From |
| --- | --- |
| `KEYCARD_INFRA_PLAN_CLIENT_ID`, `KEYCARD_INFRA_CLIENT_ID` | Keycard's `fx_aggregator_infra` output |
| `GCP_INFRA_PLAN_SERVICE_ACCOUNT`, `GCP_INFRA_PLAN_WORKLOAD_IDENTITY_PROVIDER` | gcp-foundation's `fx_aggregator.ci.plan` |
| `GCP_INFRA_SERVICE_ACCOUNT`, `GCP_INFRA_WORKLOAD_IDENTITY_PROVIDER` | gcp-foundation's `fx_aggregator.ci.infra` |

Each job is skipped until its variables are set.

By hand, `keycard.toml` here points `keycard run` at the markets zone's Google `admin` tier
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

The `admin` tier is needed: `edit` can't change Cloud Run.

## What was set up by hand

1. `lyman-thorndike/keycard`: FX Aggregator Release (`fx_aggregator_release.tf`), the
   markets zone's Google tiers (`google.tf`) and sign-in through the organisation's
   built-in zone (`sign_in.tf`).
2. The markets zone's Google OAuth client, with redirect URI
   `https://jqp41bege1awcemf8tlvo5o97c.keycard.cloud/oauth/2/redirect`. Its consent
   screen is External, in Testing, with the people who use it as test users: Internal
   still pointed at Short Rib Labs after the project moved organisations.
3. The repository variables: `GCP_WORKLOAD_IDENTITY_PROVIDER` and `GCP_SERVICE_ACCOUNT`
   from gcp-foundation's `fx_aggregator` output, `GCP_PROJECT_ID`, `GCP_REGION`, and
   `KEYCARD_ISSUER` and `KEYCARD_RELEASE_CLIENT_ID` from Keycard's
   `fx_aggregator_release` output.

The rest of what used to be listed here (the project move, the organisation policy
exception, the state bucket) is gcp-foundation's now.

The first apply started the service on Google's sample image. `deploy.yml` deploys the
real one, and applies leave the image alone.

## fxagg.lymanthorndike.co

The service also answers on `fxagg.lymanthorndike.co`, through a Cloud Run domain mapping
(the module's `custom_domain`) and a CNAME to `ghs.googlehosted.com` in Cloudflare, created
here, unproxied, so Google can issue the certificate.

- **Google:** creating a domain mapping needs a verified owner of `lymanthorndike.co`,
  and Search Console won't add a service account as one. So a verified owner created the
  mapping by hand (`gcloud beta run domain-mappings create --service fx-aggregator
  --domain fxagg.lymanthorndike.co --region us-west1`), and Terraform imports it. Managing
  it needs only Cloud Run rights. If a change ever replaces it, a verified owner has to
  create it again. Keep the `google-site-verification` TXT record on the zone's apex.
- **Cloudflare:** the workflow gets `CLOUDFLARE_API_TOKEN` from the markets zone's vault in
  Keycard (`cloudflare.tf` in `lyman-thorndike/keycard`): `plan` gets a token with Zone:Read
  and DNS:Read on the zone, `apply` one with Zone:Read and DNS:Edit. Cloudflare doesn't
  federate, so these are stored tokens, released per job and logged.
