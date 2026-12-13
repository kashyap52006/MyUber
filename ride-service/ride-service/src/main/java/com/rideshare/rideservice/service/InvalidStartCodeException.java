package com.rideshare.rideservice.service;

public class InvalidStartCodeException extends RuntimeException {

    public InvalidStartCodeException(String message) {
        super(message);
    }
}
