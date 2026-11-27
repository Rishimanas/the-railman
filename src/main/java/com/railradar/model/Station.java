package com.railradar.model;

import jakarta.persistence.*;

@Entity
@Table(name = "stations", indexes = {
    @Index(name = "idx_lat_lng", columnList = "latitude, longitude")
})
public class Station {
    @Id
    private String code;
    private String name;
    private double latitude;
    private double longitude;

    public Station() {}
    public Station(String code, String name, double latitude, double longitude) {
        this.code = code;
        this.name = name;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String getCode() { return code; }
    public String getName() { return name; }
    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }
}
