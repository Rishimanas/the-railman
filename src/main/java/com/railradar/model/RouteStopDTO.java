package com.railradar.model;

public class RouteStopDTO {
    public int seq;
    public String trainName;
    public String code;
    public String name;
    public double lat;
    public double lng;
    public String arrival;
    public String departure;
    public int day;

    public RouteStopDTO(int seq, String code, String name, double lat, double lng, String arrival, String departure, int day) {
        this.seq = seq;
        this.code = code;
        this.name = name;
        this.lat = lat;
        this.lng = lng;
        this.arrival = arrival;
        this.departure = departure;
        this.day = day;
    }
}
