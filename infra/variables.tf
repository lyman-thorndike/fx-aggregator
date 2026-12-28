variable "project_id" {
  type        = string
  description = "Google Cloud project: lyman-thorndike."
  default     = "lyman-thorndike"
}

variable "region" {
  type        = string
  description = "Region for Cloud Run and Artifact Registry."
  default     = "us-west1"
}

variable "keycard_issuer" {
  type        = string
  description = "The Keycard markets zone's URL, which signs the workflows' tokens: keycard_issuer in lyman-thorndike/keycard's fx_aggregator_release output."
}

variable "keycard_audience" {
  type        = string
  description = "The audience those tokens carry: google_audience in the fx_aggregator_release output."
}

variable "keycard_subject" {
  type        = string
  description = "The subject those tokens carry, FX Aggregator Release's identifier: google_subject in the fx_aggregator_release output."
}

variable "cost_centre" {
  type        = string
  description = "cost-centre label for every resource."
  default     = "markets-demo"
}

variable "owner" {
  type        = string
  description = "owner label for every resource."
  default     = "sam-whitaker"
}
