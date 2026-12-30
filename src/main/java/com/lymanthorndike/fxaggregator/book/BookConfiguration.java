package com.lymanthorndike.fxaggregator.book;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.scorecard.Scorecards;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BookConfiguration.StreamProperties.class)
class BookConfiguration {

	@ConfigurationProperties("book.stream")
	record StreamProperties(@DefaultValue("15m") Duration lifetime) {
		StreamProperties {
			if (lifetime.compareTo(Duration.ofMillis(1)) < 0 || lifetime.compareTo(Duration.ofMinutes(15)) > 0) {
				throw new IllegalArgumentException("book.stream.lifetime must be between 1ms and 15m");
			}
		}
	}

	@Bean
	Books books(ProviderRegistry registry, Clock clock) {
		return new Books(registry, clock);
	}

	@Bean
	SpreadHistory spreadHistory(Books books) {
		return new SpreadHistory(books.clock(), (pair, at) -> books.snapshot(pair, at).topOfBook());
	}

	@Bean
	Scorecards scorecards(Books books, Clock clock) {
		return new Scorecards(books.registry().all().stream().map(LiquidityProvider::id).toList(), clock, books::snapshot);
	}

	@Bean(destroyMethod = "shutdownNow")
	ScheduledThreadPoolExecutor bookScheduler() {
		var scheduler = new ScheduledThreadPoolExecutor(2, Thread.ofPlatform().name("book-stream-", 0).factory());
		scheduler.setRemoveOnCancelPolicy(true);
		scheduler.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
		return scheduler;
	}

}
