package com.lymanthorndike.fxaggregator.book;

import java.time.Clock;
import java.util.concurrent.ScheduledThreadPoolExecutor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

@Configuration(proxyBeanMethods = false)
class BookConfiguration {

	@Bean
	Books books(ProviderRegistry registry, Clock clock) {
		return new Books(registry, clock);
	}

	@Bean(destroyMethod = "shutdownNow")
	ScheduledThreadPoolExecutor bookScheduler() {
		var scheduler = new ScheduledThreadPoolExecutor(2, Thread.ofPlatform().name("book-stream-", 0).factory());
		scheduler.setRemoveOnCancelPolicy(true);
		return scheduler;
	}

}
