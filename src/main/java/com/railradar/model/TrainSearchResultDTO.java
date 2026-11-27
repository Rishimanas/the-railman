package com.railradar.model;

public class TrainSearchResultDTO {
    public String trainNumber;
    public String trainName;
    public String originCode;
    public String originName;
    public String destinationCode;
    public String destinationName;
    public String fromDeparture;
    public String toArrival;
    public boolean isLiveNow;
    public String runningDays;

    public TrainSearchResultDTO(String trainNumber, String trainName, String originCode, String originName,
                                String destinationCode, String destinationName, String fromDeparture,
                                String toArrival, boolean isLiveNow, String runningDays) {
        this.trainNumber = trainNumber;
        this.trainName = trainName;
        this.originCode = originCode;
        this.originName = originName;
        this.destinationCode = destinationCode;
        this.destinationName = destinationName;
        this.fromDeparture = fromDeparture;
        this.toArrival = toArrival;
        this.isLiveNow = isLiveNow;
        this.runningDays = runningDays;
    }
}