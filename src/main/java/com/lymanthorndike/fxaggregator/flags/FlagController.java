package com.lymanthorndike.fxaggregator.flags;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RegisterReflectionForBinding(FeatureFlags.Status.class)
class FlagController {

	private final FeatureFlags flags;

	FlagController(FeatureFlags flags) {
		this.flags = flags;
	}

	@GetMapping("/api/flags/status")
	FeatureFlags.Status status() {
		return flags.status();
	}

}
