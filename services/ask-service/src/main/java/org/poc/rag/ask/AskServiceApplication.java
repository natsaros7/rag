package org.poc.rag.ask;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class AskServiceApplication {

    public static void main(final String[] args) {
        SpringApplication.run(AskServiceApplication.class, args);
    }
}
