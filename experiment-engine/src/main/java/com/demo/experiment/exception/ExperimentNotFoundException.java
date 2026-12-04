package com.demo.experiment.exception;

public class ExperimentNotFoundException extends RuntimeException {

    public ExperimentNotFoundException(String experimentId) {
        super("experiment " + experimentId + " not found");
    }
}
