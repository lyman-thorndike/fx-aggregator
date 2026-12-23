terraform {
  required_version = ">= 1.6"
  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 7.0"
    }
  }

  # Created by hand before the first init; see README.md.
  backend "gcs" {
    bucket = "lyman-thorndike-tfstate-fx-aggregator"
    prefix = "infra"
  }
}
