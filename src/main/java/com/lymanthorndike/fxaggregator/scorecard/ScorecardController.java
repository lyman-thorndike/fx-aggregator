package com.lymanthorndike.fxaggregator.scorecard;

import java.util.List;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/scorecards")
@RegisterReflectionForBinding({ Scorecards.Card.class, Scorecards.Metrics.class })
class ScorecardController {
	private final Scorecards scorecards;

	ScorecardController(Scorecards scorecards) {
		this.scorecards = scorecards;
	}

	@GetMapping
	List<Scorecards.Card> all() {
		return scorecards.snapshot();
	}

	@GetMapping("/{provider}")
	Scorecards.Card one(@PathVariable String provider) {
		return all().stream().filter(card -> card.provider().equals(provider)).findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
