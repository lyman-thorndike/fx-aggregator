output "url" {
  description = "fx-aggregator's run.app URL."
  value       = module.fx_aggregator.uri
}

output "custom_url" {
  description = "fx-aggregator's URL on its custom domain."
  value       = module.fx_aggregator.custom_domain_url
}
