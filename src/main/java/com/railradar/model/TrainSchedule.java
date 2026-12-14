package com.railradar.model;

import jakarta.persistence.*;

@Entity
@Table(name = "train_schedules", indexes = {
    @Index(name = "idx_train_num", columnList = "trainNumber"),
    @Index(name = "idx_station_code", columnList = "stationCode")
})
public class TrainSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String trainNumber;
    private String trainName;
    private String stationCode;
    private int stopSequence;
    private String runsOn = "MON,TUE,WED,THU,FRI,SAT,SUN";
    public String getRunsOn() { return runsOn; }
    public void setRunsOn(String runsOn) { this.runsOn = runsOn; }
    private String arrivalTime;
    private String departureTime;
    private int dayCount;

    public TrainSchedule() {}
    public String getTrainNumber() { return trainNumber; }
    public void setTrainNumber(String trainNumber) { this.trainNumber = trainNumber; }
    public String getTrainName() { return trainName; }
    public void setTrainName(String trainName) { this.trainName = trainName; }
    public String getStationCode() { return stationCode; }
    public void setStationCode(String stationCode) { this.stationCode = stationCode; }
    public int getStopSequence() { return stopSequence; }
    public void setStopSequence(int stopSequence) { this.stopSequence = stopSequence; }
    public String getArrivalTime() { return arrivalTime; }
    public void setArrivalTime(String arrivalTime) { this.arrivalTime = arrivalTime; }
    public String getDepartureTime() { return departureTime; }
    public void setDepartureTime(String departureTime) { this.departureTime = departureTime; }
    public int getDayCount() { return dayCount; }
    public void setDayCount(int dayCount) { this.dayCount = dayCount; }
}
