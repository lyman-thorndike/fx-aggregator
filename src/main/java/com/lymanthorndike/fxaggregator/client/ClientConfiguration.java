package com.lymanthorndike.fxaggregator.client;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ClientConfiguration.Directory.class)
class ClientConfiguration {
	@ConfigurationProperties("fx")
	record Directory(List<Client> clients) {}

	@Bean
	Clients clients(Directory directory) {
		return new Clients(directory.clients());
	}
}
