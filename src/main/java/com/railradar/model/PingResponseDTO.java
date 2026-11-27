package com.railradar.model;

public class PingResponseDTO {
    public boolean accepted;
    public String message;
    public LiveTrainPositionDTO livePosition;

    public PingResponseDTO(boolean accepted, String message, LiveTrainPositionDTO livePosition) {
        this.accepted = accepted;
        this.message = message;
        this.livePosition = livePosition;
    }
}