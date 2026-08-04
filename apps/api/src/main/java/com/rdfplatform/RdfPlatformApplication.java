package com.rdfplatform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RdfPlatformApplication {
    public static void main(String[] args) {
        SpringApplication.run(RdfPlatformApplication.class, args);
    }
}
