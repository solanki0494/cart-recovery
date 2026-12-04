package com.demo.verifier;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class PipelineVerifierApplication {

    /** Runs the scenario once and exits with 0 (all checks passed) or 1. */
    public static void main(String[] args) {
        System.exit(SpringApplication.exit(SpringApplication.run(PipelineVerifierApplication.class, args)));
    }
}
