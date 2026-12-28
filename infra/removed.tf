# Moved to lyman-thorndike/gcp-foundation, which imported them. Released here without
# being destroyed. Once applied these do nothing, and can be deleted.

removed {
  from = google_project_service.services
  lifecycle { destroy = false }
}

removed {
  from = google_artifact_registry_repository.services
  lifecycle { destroy = false }
}

removed {
  from = google_artifact_registry_repository_iam_member.deployer
  lifecycle { destroy = false }
}

removed {
  from = google_service_account.deployer
  lifecycle { destroy = false }
}

removed {
  from = google_iam_workload_identity_pool.keycard
  lifecycle { destroy = false }
}

removed {
  from = google_iam_workload_identity_pool_provider.keycard_markets
  lifecycle { destroy = false }
}

removed {
  from = google_service_account_iam_member.deployer_federation
  lifecycle { destroy = false }
}

# cloud-run-service v0.2.0 no longer creates these.
removed {
  from = module.fx_aggregator.google_service_account.runtime
  lifecycle { destroy = false }
}

removed {
  from = module.fx_aggregator.google_service_account_iam_member.deployer_act_as
  lifecycle { destroy = false }
}
