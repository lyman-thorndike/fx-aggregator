# fx-aggregator's Cloud Run service in the lyman-thorndike Google Cloud project.
#
# Sized for Google's free tier: it scales to zero, is billed for CPU only while
# serving, and is capped at one instance (terraform-modules' cloud-run-service).
#
# Everything around it belongs to the platform team, in lyman-thorndike/gcp-foundation:
# the accounts it runs and deploys as, the Keycard trust, the image repository and the
# bucket this state lives in. This configuration can't change any of them.
#
# The service also answers on fxagg.lymanthorndike.co: a Cloud Run domain mapping (no
# load balancer, so still free) and its CNAME in Cloudflare. Google maps only a domain
# whose owner it has verified, and fx-aggregator-infra is one of the verified owners
# of lymanthorndike.co in Search Console.

provider "google" {
  project = var.project_id
  region  = var.region
}

# The token comes from CLOUDFLARE_API_TOKEN, which the infra workflow gets from
# Keycard's vault: read-only for plans, DNS edit for applies on main.
provider "cloudflare" {}

locals {
  # From gcp-foundation's fx_aggregator output.
  runtime_service_account = "fx-aggregator-run@${var.project_id}.iam.gserviceaccount.com"
  deployer                = "serviceAccount:cloud-run-deployer@${var.project_id}.iam.gserviceaccount.com"
  custom_domain           = "${var.hostname}.${var.cloudflare_zone}"
}

module "fx_aggregator" {
  source = "git::https://github.com/lyman-thorndike/terraform-modules.git//modules/cloud-run-service?ref=domain-mapping-adoptable"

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
  custom_domain       = local.custom_domain
}

data "cloudflare_zone" "this" {
  filter = {
    name = var.cloudflare_zone
  }
}

# Not proxied: Google issues the certificate for the domain mapping, and it can
# only do that while the name resolves to Google. The target is fixed for a
# subdomain, so the record doesn't wait on the mapping, and both are created in
# the same apply.
resource "cloudflare_dns_record" "fx_aggregator" {
  zone_id = data.cloudflare_zone.this.zone_id
  name    = local.custom_domain
  type    = "CNAME"
  content = "ghs.googlehosted.com"
  ttl     = 300
  proxied = false
  comment = "fx-aggregator on Cloud Run (fx-aggregator/infra)"
}

# Created by hand by a verified owner of lymanthorndike.co (gcloud beta run
# domain-mappings create): creating a mapping needs one, and Search Console won't
# take fx-aggregator-infra as an owner. Reading and managing it needs only Cloud
# Run rights, so Terraform owns it from here. A change that replaces it needs a
# verified owner to create it again.
import {
  to = module.fx_aggregator.google_cloud_run_domain_mapping.this[0]
  id = "locations/${var.region}/namespaces/${var.project_id}/domainmappings/${local.custom_domain}"
}
