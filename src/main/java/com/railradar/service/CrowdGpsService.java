package com.railradar.service;

import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class CrowdGpsService {

    public static class PassengerPing {
        public String sessionId;
        public double lat;
        public double lng;
        public double speedKmph;
        public long timestampSec;
        public boolean isCrossingSpot;
    }

    public static class FusedCrowdLocation {
        public double lat;
        public double lng;
        public double avgSpeedKmph;
        public int activePassengers;
        public long lastUpdatedSec;
        public boolean isSpotterVerified;
    }

    private final TrainScheduleRepository scheduleRepo;
    private final StationRepository stationRepo;
    private final Map<String, Map<String, PassengerPing>> trainPings = new ConcurrentHashMap<>();
    private final Map<String, Station> stationCache = new ConcurrentHashMap<>();

    public CrowdGpsService(TrainScheduleRepository scheduleRepo, StationRepository stationRepo) {
        this.scheduleRepo = scheduleRepo;
        this.stationRepo = stationRepo;
    }

    private void ensureCache() {
        if (stationCache.isEmpty()) {
            stationRepo.findAll().forEach(s -> stationCache.put(s.getCode().trim().toUpperCase(), s));
        }
    }

    public boolean submitPassengerPing(String trainNumber, String sessionId, double lat, double lng, double speedKmph, boolean isCrossingSpot) {
        ensureCache();
        List<TrainSchedule> stops = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(trainNumber);
        if (stops.isEmpty()) return false;

        double minDistToRouteKm = Double.MAX_VALUE;
        for (TrainSchedule stop : stops) {
            Station st = stationCache.get(stop.getStationCode().trim().toUpperCase());
            if (st != null) {
                double d = haversineKm(lat, lng, st.getLatitude(), st.getLongitude());
                if (d < minDistToRouteKm) minDistToRouteKm = d;
            }
        }

        if (minDistToRouteKm > 6.0) {
            return false;
        }

        PassengerPing ping = new PassengerPing();
        ping.sessionId = sessionId;
        ping.lat = lat;
        ping.lng = lng;
        ping.speedKmph = Math.max(0, speedKmph);
        ping.timestampSec = Instant.now().getEpochSecond();
        ping.isCrossingSpot = isCrossingSpot;

        trainPings.computeIfAbsent(trainNumber, k -> new ConcurrentHashMap<>()).put(sessionId, ping);
        return true;
    }

    public FusedCrowdLocation getFusedLocation(String trainNumber) {
        Map<String, PassengerPing> pingsMap = trainPings.get(trainNumber);
        if (pingsMap == null || pingsMap.isEmpty()) return null;

        long now = Instant.now().getEpochSecond();
        // Keep onboard pings for 3 mins, crossing sightings for 12 mins
        pingsMap.entrySet().removeIf(e -> {
            long ttl = e.getValue().isCrossingSpot ? 720 : 180;
            return (now - e.getValue().timestampSec) > ttl;
        });
        if (pingsMap.isEmpty()) return null;

        List<Double> lats = new ArrayList<>();
        List<Double> lngs = new ArrayList<>();
        double speedSum = 0;
        long latestTs = 0;
        boolean anySpotter = false;

        for (PassengerPing p : pingsMap.values()) {
            lats.add(p.lat);
            lngs.add(p.lng);
            speedSum += p.speedKmph;
            if (p.timestampSec > latestTs) latestTs = p.timestampSec;
            if (p.isCrossingSpot) anySpotter = true;
        }

        Collections.sort(lats);
        Collections.sort(lngs);
        int mid = lats.size() / 2;

        FusedCrowdLocation fused = new FusedCrowdLocation();
        fused.lat = lats.get(mid);
        fused.lng = lngs.get(mid);
        fused.avgSpeedKmph = Math.round((speedSum / lats.size()) * 10.0) / 10.0;
        fused.activePassengers = lats.size();
        fused.lastUpdatedSec = latestTs;
        fused.isSpotterVerified = anySpotter;
        return fused;
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
}