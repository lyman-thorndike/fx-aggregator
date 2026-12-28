# fx-aggregator's hosting in the lyman-thorndike Google Cloud project: its Cloud Run
# service, the Artifact Registry repository its images go to, and the identity its
# publish and deploy workflows use.
#
# Everything is sized for Google's free tier: the service scales to zero, is billed
# for CPU only while serving, and is capped at one instance (terraform-modules'
# cloud-run-service module), and the repository keeps only recent images.
#
# The workflows hold no Google key. They get a token from Keycard's markets zone
# (application FX Aggregator Release, in lyman-thorndike/keycard), and Google's
# workload identity federation trusts that zone and swaps the token for the
# cloud-run-deployer service account.

provider "google" {
  project = var.project_id
  region  = var.region
}

locals {
  labels = {
    cost-centre         = var.cost_centre
    data-classification = "public"
    owner               = var.owner
  }
}

resource "google_project_service" "services" {
  for_each = toset([
    "run.googleapis.com",
    "artifactregistry.googleapis.com",
    "iam.googleapis.com",
    "iamcredentials.googleapis.com",
    "sts.googleapis.com",
  ])
  service            = each.value
  disable_on_destroy = false
}

# Images for the estate's services. Each publish adds several versions to an image
# (the image, its BuildKit attestations, the cosign signature and the SBOM
# attestation), so keep enough for a few publishes: deleting a deployed image's
# signature would make deploy.yml refuse to redeploy it.
resource "google_artifact_registry_repository" "services" {
  repository_id = "services"
  location      = var.region
  format        = "DOCKER"
  description   = "Images for Lyman, Thorndike's services"
  labels        = local.labels

  cleanup_policy_dry_run = false

  cleanup_policies {
    id     = "keep-recent"
    action = "KEEP"
    most_recent_versions {
      keep_count = 20
    }
  }

  cleanup_policies {
    id     = "delete-older"
    action = "DELETE"
    condition {
      tag_state  = "ANY"
      older_than = "604800s"
    }
  }

  depends_on = [google_project_service.services]
}

# --- The identity publish and deploy use -------------------------------------

resource "google_service_account" "deployer" {
  account_id   = "cloud-run-deployer"
  display_name = "Pushes images and deploys Cloud Run services from CI"
}

resource "google_iam_workload_identity_pool" "keycard" {
  workload_identity_pool_id = "keycard"
  display_name              = "Keycard"
  description               = "Lyman, Thorndike's Keycard zones"

  depends_on = [google_project_service.services]
}

# Trusts tokens the markets zone signs for its Google Cloud Run resource, and only
# those whose subject is FX Aggregator Release.
resource "google_iam_workload_identity_pool_provider" "keycard_markets" {
  workload_identity_pool_id          = google_iam_workload_identity_pool.keycard.workload_identity_pool_id
  workload_identity_pool_provider_id = "markets"
  display_name                       = "Keycard markets zone"

  oidc {
    issuer_uri        = var.keycard_issuer
    allowed_audiences = [var.keycard_audience]
  }

  attribute_mapping = {
    "google.subject" = "assertion.sub"
  }
  attribute_condition = "assertion.sub == '${var.keycard_subject}'"
}

resource "google_service_account_iam_member" "deployer_federation" {
  service_account_id = google_service_account.deployer.name
  role               = "roles/iam.workloadIdentityUser"
  member             = "principal://iam.googleapis.com/${google_iam_workload_identity_pool.keycard.name}/subject/${var.keycard_subject}"
}

resource "google_artifact_registry_repository_iam_member" "deployer" {
  location   = google_artifact_registry_repository.services.location
  repository = google_artifact_registry_repository.services.name
  role       = "roles/artifactregistry.writer"
  member     = "serviceAccount:${google_service_account.deployer.email}"
}

# --- The service ---------------------------------------------------------------

module "fx_aggregator" {
  source = "git::ssh://git@github.com/lyman-thorndike/terraform-modules.git//modules/cloud-run-service?ref=cloud-run-service/v0.1.0"

  name                = "fx-aggregator"
  project_id          = var.project_id
  region              = var.region
  public              = true
  deployer_members    = ["serviceAccount:${google_service_account.deployer.email}"]
  health_check_path   = "/actuator/health/readiness"
  cost_centre         = var.cost_centre
  data_classification = "public"
  owner               = var.owner

  depends_on = [google_project_service.services]
}
