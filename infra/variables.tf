variable "project_id" {
  type        = string
  description = "Google Cloud project: lyman-thorndike."
  default     = "lyman-thorndike"
}

variable "region" {
  type        = string
  description = "Cloud Run region."
  default     = "us-west1"
}

variable "cost_centre" {
  type        = string
  description = "cost-centre label."
  default     = "markets-demo"
}

variable "owner" {
  type        = string
  description = "owner label."
  default     = "sam-whitaker"
}

variable "cloudflare_zone" {
  type        = string
  description = "Cloudflare zone the service's hostname is in."
  default     = "lymanthorndike.co"
}

variable "hostname" {
  type        = string
  description = "The service's name inside cloudflare_zone."
  default     = "fxagg"
}
