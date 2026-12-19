package com.railradar.model;

import java.util.List;

public class LiveTrainPositionDTO {
    public String trainNumber;
    public String trainName;
    public double lat;
    public double lng;
    public String crossingStationName;
    public String crossingStationCode;
    public double crossingDistanceKm;
    public String crossingStatus;
    public String nearestStationName;
    public String nearestStationCode;
    public double distanceKm;
    public String sectionFromCode;
    public String sectionFromName;
    public String sectionToCode;
    public String sectionToName;
    public String lastDeparture;
    public String nextArrival;
    public int delayMinutes;
    public String liveSource;
    public int onboardCount;
    public double speedKmph;
    public double bearingDeg;
    public String runInstanceLabel;
    public String originDayName;
    public int progressPercent;
    public List<LiveTrainPositionDTO> activeRakes;
}