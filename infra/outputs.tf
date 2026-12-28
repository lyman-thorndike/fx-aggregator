output "url" {
  description = "fx-aggregator's run.app URL."
  value       = module.fx_aggregator.uri
}

# The repository variables publish.yml and deploy.yml read, besides the Keycard ones.
output "repository_variables" {
  description = "fx-aggregator's GCP_* repository variables."
  value = {
    GCP_PROJECT_ID                 = var.project_id
    GCP_REGION                     = var.region
    GCP_WORKLOAD_IDENTITY_PROVIDER = google_iam_workload_identity_pool_provider.keycard_markets.name
    GCP_SERVICE_ACCOUNT            = google_service_account.deployer.email
  }
}

output "image_repository" {
  description = "Where publish.yml pushes images."
  value       = "${var.region}-docker.pkg.dev/${var.project_id}/${google_artifact_registry_repository.services.repository_id}"
}
