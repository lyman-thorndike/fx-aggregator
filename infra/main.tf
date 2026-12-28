# fx-aggregator's Cloud Run service in the lyman-thorndike Google Cloud project.
#
# Sized for Google's free tier: it scales to zero, is billed for CPU only while
# serving, and is capped at one instance (terraform-modules' cloud-run-service).
#
# Everything around it belongs to the platform team, in lyman-thorndike/gcp-foundation:
# the accounts it runs and deploys as, the Keycard trust, the image repository and the
# bucket this state lives in. This configuration can't change any of them.

provider "google" {
  project = var.project_id
  region  = var.region
}

locals {
  # From gcp-foundation's fx_aggregator output.
  runtime_service_account = "fx-aggregator-run@${var.project_id}.iam.gserviceaccount.com"
  deployer                = "serviceAccount:cloud-run-deployer@${var.project_id}.iam.gserviceaccount.com"
}

module "fx_aggregator" {
  source = "git::ssh://git@github.com/lyman-thorndike/terraform-modules.git//modules/cloud-run-service?ref=cloud-run-service/v0.2.0"

  name                = "fx-aggregator"
  project_id          = var.project_id
  region              = var.region
  service_account     = local.runtime_service_account
  public              = true
  deployer_members    = [local.deployer]
  health_check_path   = "/actuator/health/readiness"
  cost_centre         = var.cost_centre
  data_classification = "public"
  owner               = var.owner
}
