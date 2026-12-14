package com.railradar.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.railradar.model.LiveTrainPositionDTO;
import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import org.springframework.stereotype.Service;

import java.io.File;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.stream.Collectors;

@Service
public class LiveRadarService {

    public static class DirectTrainItem {
        public String trainNumber;
        public String trainName;
        public String fromCode;
        public String toCode;
        public String fromDeparture;
        public String toArrival;
        public boolean isLiveNow;
        public boolean exactStationMatch;
    }

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final CrowdGpsService crowdGpsService;
    private final Map<String, Station> stationCache = new ConcurrentHashMap<>();
    private final Map<String, List<TrainSchedule>> scheduleCache = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> stationToTrainsCache = new ConcurrentHashMap<>();
    private final Map<String, Integer> liveDelayCache = new ConcurrentHashMap<>();
    private final Set<String> cancelledToday = new CopyOnWriteArraySet<>(Set.of("22839", "20839"));

    public LiveRadarService(StationRepository stationRepo, TrainScheduleRepository scheduleRepo, CrowdGpsService crowdGpsService) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.crowdGpsService = crowdGpsService;
    }

    public void updateTrainDelay(String trainNumber, int delayMinutes) {
        liveDelayCache.put(trainNumber, delayMinutes);
    }

    public void setTrainCancelledToday(String trainNumber, boolean cancelled) {
        if (cancelled) cancelledToday.add(trainNumber.trim());
        else cancelledToday.remove(trainNumber.trim());
    }

    private void ensureCaches() {
        if (stationCache.isEmpty()) {
            stationRepo.findAll().forEach(s -> stationCache.put(s.getCode(), s));
        }
        if (scheduleCache.isEmpty()) {
            synchronized (this) {
                if (scheduleCache.isEmpty()) {
                    loadFromSchedulesJson();
                }
            }
        }
    }

    private void loadFromSchedulesJson() {
        File file = new File("data/schedules.json");
        if (!file.exists()) {
            System.out.println("[RADAR CACHE] data/schedules.json not found!");
            return;
        }
        try (JsonParser parser = new JsonFactory().createParser(file)) {
            if (parser.nextToken() != JsonToken.START_ARRAY) return;

            Map<String, List<TrainSchedule>> tempSched = new HashMap<>(13000);
            Map<String, Set<String>> tempStTrains = new HashMap<>(9500);
            Map<String, String> internPool = new HashMap<>(25000);
            int seqCounter = 0;
            String lastTrain = "";

            while (parser.nextToken() == JsonToken.START_OBJECT) {
                String trainNo = "";
                String trainName = "";
                String stationCode = "";
                String arrival = "None";
                String departure = "None";
                String runsOn = "MON,TUE,WED,THU,FRI,SAT,SUN";
                int day = 1;

                while (parser.nextToken() != JsonToken.END_OBJECT) {
                    String field = parser.getCurrentName();
                    parser.nextToken();
                    if (field == null) continue;
                    switch (field) {
                        case "train_number" -> trainNo = parser.getValueAsString("");
                        case "train_name" -> trainName = parser.getValueAsString("");
                        case "station_code" -> stationCode = parser.getValueAsString("");
                        case "arrival" -> arrival = parser.getValueAsString("None");
                        case "departure" -> departure = parser.getValueAsString("None");
                        case "day" -> day = parser.getValueAsInt(1);
                        case "runs_on" -> runsOn = parser.getValueAsString("MON,TUE,WED,THU,FRI,SAT,SUN");
                    }
                }

                if (trainNo.isEmpty() || stationCode.isEmpty()) continue;
                if (!trainNo.equals(lastTrain)) {
                    seqCounter = 1;
                    lastTrain = trainNo;
                } else {
                    seqCounter++;
                }

                trainNo = internPool.computeIfAbsent(trainNo, k -> k);
                trainName = internPool.computeIfAbsent(trainName, k -> k);
                stationCode = internPool.computeIfAbsent(stationCode, k -> k);
                arrival = internPool.computeIfAbsent(arrival, k -> k);
                departure = internPool.computeIfAbsent(departure, k -> k);
                runsOn = internPool.computeIfAbsent(runsOn, k -> k);

                TrainSchedule ts = new TrainSchedule();
                ts.setTrainNumber(trainNo);
                ts.setTrainName(trainName);
                ts.setStationCode(stationCode);
                ts.setArrivalTime(arrival);
                ts.setDepartureTime(departure);
                ts.setDayCount(day);
                ts.setStopSequence(seqCounter);
                ts.setRunsOn(runsOn);

                tempSched.computeIfAbsent(trainNo, k -> new ArrayList<>(24)).add(ts);
                tempStTrains.computeIfAbsent(stationCode, k -> new HashSet<>(8)).add(trainNo);
            }

            scheduleCache.putAll(tempSched);
            stationToTrainsCache.putAll(tempStTrains);
            System.out.println("[RADAR CACHE] Stream-loaded ALL " + scheduleCache.size() + " trains directly into RAM!");
        } catch (Exception e) {
            System.err.println("[RADAR CACHE ERROR] " + e.getMessage());
        }
    }

    public List<LiveTrainPositionDTO> getLiveTrainsInBounds(double minLat, double maxLat, double minLng, double maxLng) {
        ensureCaches();
        Set<String> candidateSet = new HashSet<>();
        for (Station st : stationCache.values()) {
            if (st.getLatitude() >= minLat && st.getLatitude() <= maxLat &&
                st.getLongitude() >= minLng && st.getLongitude() <= maxLng) {
                Set<String> trainsAtSt = stationToTrainsCache.get(st.getCode());
                if (trainsAtSt != null) {
                    candidateSet.addAll(trainsAtSt);
                }
            }
        }
        if (candidateSet.isEmpty()) return Collections.emptyList();

        List<String> candidateTrains = candidateSet.stream()
                .sorted((a, b) -> {
                    boolean aReg = a.startsWith("1") || a.startsWith("2");
                    boolean bReg = b.startsWith("1") || b.startsWith("2");
                    if (aReg != bReg) return aReg ? -1 : 1;
                    return a.compareTo(b);
                })
                .limit(250)
                .collect(Collectors.toList());

        LocalTime nowIst = LocalTime.now(ZoneId.of("Asia/Kolkata"));
        int nowSec = nowIst.toSecondOfDay();

        List<LiveTrainPositionDTO> liveList = new ArrayList<>();
        for (String trainNo : candidateTrains) {
            LiveTrainPositionDTO pos = calculateTrainPosition(trainNo, nowSec);
            if (pos != null && pos.lat >= minLat && pos.lat <= maxLat && pos.lng >= minLng && pos.lng <= maxLng) {
                liveList.add(pos);
                if (liveList.size() >= 85) break;
            }
        }
        return liveList;
    }

    public LiveTrainPositionDTO getSingleTrainLivePosition(String trainNumber) {
        ensureCaches();
        LocalTime nowIst = LocalTime.now(ZoneId.of("Asia/Kolkata"));
        return calculateTrainPosition(trainNumber, nowIst.toSecondOfDay());
    }

    public List<DirectTrainItem> findDirectTrainsBetween(String rawFrom, String rawTo) {
        ensureCaches();
        String fromCode = extractStationCode(rawFrom);
        String toCode = extractStationCode(rawTo);
        if (fromCode.isEmpty() || toCode.isEmpty()) return Collections.emptyList();

        Set<String> fromHubs = expandCityHubs(fromCode);
        Set<String> toHubs = expandCityHubs(toCode);

        Set<String> candidateTrains = new HashSet<>();
        for (String fc : fromHubs) {
            Set<String> list = stationToTrainsCache.get(fc);
            if (list != null) candidateTrains.addAll(list);
        }

        LocalTime nowIst = LocalTime.now(ZoneId.of("Asia/Kolkata"));
        int nowSec = nowIst.toSecondOfDay();
        List<DirectTrainItem> results = new ArrayList<>();

        for (String trainNo : candidateTrains) {
            List<TrainSchedule> stops = scheduleCache.get(trainNo);
            if (stops == null || stops.size() < 2) continue;

            TrainSchedule matchedFrom = null;
            TrainSchedule matchedTo = null;

            for (TrainSchedule st : stops) {
                String code = st.getStationCode();
                if (matchedFrom == null && fromHubs.contains(code)) {
                    matchedFrom = st;
                } else if (matchedFrom != null && toHubs.contains(code)) {
                    matchedTo = st;
                    break;
                }
            }

            if (matchedFrom != null && matchedTo != null) {
                boolean isCanc = cancelledToday.contains(trainNo);
                LiveTrainPositionDTO live = isCanc ? null : calculateTrainPosition(trainNo, nowSec);

                DirectTrainItem item = new DirectTrainItem();
                item.trainNumber = trainNo;
                item.trainName = isCanc ? (matchedFrom.getTrainName() + " [CANCELLED TODAY]") : matchedFrom.getTrainName();
                item.fromCode = matchedFrom.getStationCode();
                item.toCode = matchedTo.getStationCode();
                item.fromDeparture = (matchedFrom.getDepartureTime() != null && !matchedFrom.getDepartureTime().equalsIgnoreCase("None"))
                        ? matchedFrom.getDepartureTime() : matchedFrom.getArrivalTime();
                item.toArrival = (matchedTo.getArrivalTime() != null && !matchedTo.getArrivalTime().equalsIgnoreCase("None"))
                        ? matchedTo.getArrivalTime() : matchedTo.getDepartureTime();
                item.isLiveNow = (live != null);
                item.exactStationMatch = matchedFrom.getStationCode().equals(fromCode) && matchedTo.getStationCode().equals(toCode);
                results.add(item);
            }
        }

        results.sort((a, b) -> {
            if (a.exactStationMatch != b.exactStationMatch) return a.exactStationMatch ? -1 : 1;
            if (a.isLiveNow != b.isLiveNow) return a.isLiveNow ? -1 : 1;
            String d1 = a.fromDeparture != null ? a.fromDeparture : "";
            String d2 = b.fromDeparture != null ? b.fromDeparture : "";
            return d1.compareTo(d2);
        });

        return results;
    }

    private String extractStationCode(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toUpperCase();
        int open = s.lastIndexOf('(');
        int close = s.lastIndexOf(')');
        if (open != -1 && close > open) {
            return s.substring(open + 1, close).trim();
        }
        return s;
    }

    private Set<String> expandCityHubs(String code) {
        if (Set.of("HWH", "SHM", "SRC", "KOAA", "SDAH").contains(code)) {
            return Set.of("HWH", "SHM", "SRC", "KOAA", "SDAH");
        }
        if (Set.of("SBC", "SMVB", "YPR", "BNC", "KJM").contains(code)) {
            return Set.of("SBC", "SMVB", "YPR", "BNC", "KJM");
        }
        if (Set.of("NDLS", "DLI", "NZM", "ANVT", "DEE").contains(code)) {
            return Set.of("NDLS", "DLI", "NZM", "ANVT", "DEE");
        }
        if (Set.of("CSMT", "LTT", "DR", "BCT", "MMCT", "BDTS", "PNVL").contains(code)) {
            return Set.of("CSMT", "LTT", "DR", "BCT", "MMCT", "BDTS", "PNVL");
        }
        if (Set.of("MAS", "MS", "TBM", "PER").contains(code)) {
            return Set.of("MAS", "MS", "TBM", "PER");
        }
        if (Set.of("SC", "HYB", "KCG", "LPI", "CHZ").contains(code)) {
            return Set.of("SC", "HYB", "KCG", "LPI", "CHZ");
        }
        return Set.of(code);
    }

    private boolean isTrainRunningToday(String trainNo, int stopDayCount, String scheduleRunsOn) {
        if (cancelledToday.contains(trainNo)) return false;

        LocalDate todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        LocalDate originDate = todayIst.minusDays(Math.max(0, stopDayCount - 1));
        DayOfWeek originDay = originDate.getDayOfWeek();
        String shortDay = originDay.name().substring(0, 3);

        String runDays = (scheduleRunsOn != null && !scheduleRunsOn.isBlank())
                ? scheduleRunsOn.toUpperCase()
                : "MON,TUE,WED,THU,FRI,SAT,SUN";
        return runDays.contains(shortDay);
    }

    private LiveTrainPositionDTO calculateTrainPosition(String trainNumber, int nowSec) {
        List<TrainSchedule> allStops = scheduleCache.get(trainNumber);
        if (allStops == null || allStops.isEmpty()) {
            allStops = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(trainNumber);
        }
        if (allStops == null || allStops.size() < 2) return null;

        CrowdGpsService.FusedCrowdLocation crowd = crowdGpsService.getFusedLocation(trainNumber);
        if (crowd != null) {
            return buildFromCrowdGps(trainNumber, allStops, crowd);
        }

        int delayMins = liveDelayCache.getOrDefault(trainNumber, 0);
        int effectiveNowSec = (nowSec - (delayMins * 60) + 86400) % 86400;

        int n = allStops.size();
        Integer[] passSec = new Integer[n];
        for (int i = 0; i < n; i++) {
            Integer dep = parseTimeSeconds(allStops.get(i).getDepartureTime());
            Integer arr = parseTimeSeconds(allStops.get(i).getArrivalTime());
            passSec[i] = (dep != null) ? dep : arr;
        }

        int lastKnown = -1;
        for (int i = 0; i < n; i++) {
            if (passSec[i] != null) {
                if (lastKnown != -1 && i - lastKnown > 1) {
                    int startT = passSec[lastKnown];
                    int endT = passSec[i];
                    int span = (endT >= startT) ? (endT - startT) : ((86400 - startT) + endT);
                    int steps = i - lastKnown;
                    for (int k = 1; k < steps; k++) {
                        passSec[lastKnown + k] = (startT + (span * k) / steps) % 86400;
                    }
                }
                lastKnown = i;
            }
        }

        for (int i = 0; i < n - 1; i++) {
            TrainSchedule curr = allStops.get(i);
            TrainSchedule next = allStops.get(i + 1);

            Integer depSec = parseTimeSeconds(curr.getDepartureTime());
            if (depSec == null) depSec = passSec[i];
            Integer arrSec = parseTimeSeconds(next.getArrivalTime());
            if (arrSec == null) arrSec = passSec[i + 1];
            if (depSec == null || arrSec == null) continue;

            boolean inSegment = false;
            double progress = 0.0;

            if (arrSec >= depSec) {
                if (effectiveNowSec >= depSec && effectiveNowSec <= arrSec) {
                    inSegment = true;
                    progress = (arrSec == depSec) ? 0.5 : (double) (effectiveNowSec - depSec) / (arrSec - depSec);
                }
            } else {
                if (effectiveNowSec >= depSec || effectiveNowSec <= arrSec) {
                    inSegment = true;
                    int total = (86400 - depSec) + arrSec;
                    int elapsed = (effectiveNowSec >= depSec) ? (effectiveNowSec - depSec) : ((86400 - depSec) + effectiveNowSec);
                    progress = (total == 0) ? 0.5 : (double) elapsed / total;
                }
            }

            if (inSegment) {
                if (!isTrainRunningToday(trainNumber, curr.getDayCount(), curr.getRunsOn())) return null;
                Station s1 = stationCache.get(curr.getStationCode());
                Station s2 = stationCache.get(next.getStationCode());
                if (s1 == null || s2 == null) continue;

                double lat = s1.getLatitude() + (s2.getLatitude() - s1.getLatitude()) * progress;
                double lng = s1.getLongitude() + (s2.getLongitude() - s1.getLongitude()) * progress;

                Station crossingSt = findExactCrossingStation(lat, lng, s1);
                double crossDist = Math.round(haversineKm(lat, lng, crossingSt.getLatitude(), crossingSt.getLongitude()) * 10.0) / 10.0;
                String[] commSection = findCommercialSection(allStops, i, s1, s2);

                LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
                dto.trainNumber = curr.getTrainNumber();
                dto.trainName = curr.getTrainName();
                dto.lat = lat;
                dto.lng = lng;
                dto.crossingStationCode = crossingSt.getCode();
                dto.crossingStationName = crossingSt.getName();
                dto.crossingDistanceKm = crossDist;
                dto.crossingStatus = (crossDist <= 1.5) ? "Crossing Now" : "Passing Near";
                dto.nearestStationCode = crossingSt.getCode();
                dto.nearestStationName = crossingSt.getName();
                dto.distanceKm = crossDist;
                dto.sectionFromCode = commSection[0];
                dto.sectionFromName = commSection[1];
                dto.sectionToCode = commSection[2];
                dto.sectionToName = commSection[3];
                dto.lastDeparture = commSection[4];
                dto.nextArrival = commSection[5];
                dto.delayMinutes = delayMins;
                dto.liveSource = (delayMins > 0) ? ("Running " + delayMins + "m late") : "On Schedule";
                dto.onboardCount = 0;
                dto.speedKmph = 0;
                return dto;
            }
        }
        return null;
    }

    private LiveTrainPositionDTO buildFromCrowdGps(String trainNumber, List<TrainSchedule> allStops, CrowdGpsService.FusedCrowdLocation crowd) {
        int closestIdx = 0;
        double minStopDist = Double.MAX_VALUE;
        for (int i = 0; i < allStops.size(); i++) {
            Station st = stationCache.get(allStops.get(i).getStationCode());
            if (st != null) {
                double d = haversineKm(crowd.lat, crowd.lng, st.getLatitude(), st.getLongitude());
                if (d < minStopDist) {
                    minStopDist = d;
                    closestIdx = i;
                }
            }
        }

        Station closestSt = stationCache.get(allStops.get(closestIdx).getStationCode());
        Station crossingSt = findExactCrossingStation(crowd.lat, crowd.lng, closestSt);
        double crossDist = Math.round(haversineKm(crowd.lat, crowd.lng, crossingSt.getLatitude(), crossingSt.getLongitude()) * 10.0) / 10.0;
        String[] commSection = findCommercialSection(allStops, closestIdx, closestSt, closestSt);

        LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
        dto.trainNumber = trainNumber;
        dto.trainName = allStops.get(0).getTrainName();
        dto.lat = crowd.lat;
        dto.lng = crowd.lng;
        dto.crossingStationCode = crossingSt.getCode();
        dto.crossingStationName = crossingSt.getName();
        dto.crossingDistanceKm = crossDist;
        dto.crossingStatus = (crossDist <= 1.2) ? "Crossing Now (Live GPS)" : "Near Station (Live GPS)";
        dto.nearestStationCode = crossingSt.getCode();
        dto.nearestStationName = crossingSt.getName();
        dto.distanceKm = crossDist;
        dto.sectionFromCode = commSection[0];
        dto.sectionFromName = commSection[1];
        dto.sectionToCode = commSection[2];
        dto.sectionToName = commSection[3];
        dto.lastDeparture = commSection[4];
        dto.nextArrival = commSection[5];
        dto.delayMinutes = liveDelayCache.getOrDefault(trainNumber, 0);
        dto.liveSource = crowd.isSpotterVerified ? "Verified via Crossing Sighting" : ("Live On-Board GPS (" + crowd.activePassengers + (crowd.activePassengers == 1 ? " traveller)" : " travellers)"));
        dto.onboardCount = crowd.activePassengers;
        dto.speedKmph = crowd.avgSpeedKmph;
        return dto;
    }

    private Station findExactCrossingStation(double lat, double lng, Station fallback) {
        Station best = fallback;
        double minDist = (best != null) ? haversineKm(lat, lng, best.getLatitude(), best.getLongitude()) : Double.MAX_VALUE;

        for (Station st : stationCache.values()) {
            if (Math.abs(st.getLatitude() - lat) <= 0.25 && Math.abs(st.getLongitude() - lng) <= 0.25) {
                double d = haversineKm(lat, lng, st.getLatitude(), st.getLongitude());
                if (d < minDist) {
                    minDist = d;
                    best = st;
                }
            }
        }
        return best;
    }

    private String[] findCommercialSection(List<TrainSchedule> all, int currentRawIdx, Station s1, Station s2) {
        TrainSchedule prevComm = all.get(0);
        TrainSchedule nextComm = all.get(all.size() - 1);

        for (int i = currentRawIdx; i >= 0; i--) {
            TrainSchedule st = all.get(i);
            if (i == 0 || (st.getArrivalTime() != null && st.getDepartureTime() != null
                    && !st.getArrivalTime().equals(st.getDepartureTime())
                    && !st.getArrivalTime().equalsIgnoreCase("None"))) {
                prevComm = st;
                break;
            }
        }
        for (int i = currentRawIdx + 1; i < all.size(); i++) {
            TrainSchedule st = all.get(i);
            if (i == all.size() - 1 || (st.getArrivalTime() != null && st.getDepartureTime() != null
                    && !st.getArrivalTime().equals(st.getDepartureTime())
                    && !st.getArrivalTime().equalsIgnoreCase("None"))) {
                nextComm = st;
                break;
            }
        }

        Station c1 = stationCache.getOrDefault(prevComm.getStationCode(), s1);
        Station c2 = stationCache.getOrDefault(nextComm.getStationCode(), s2);
        return new String[]{
            c1.getCode(), c1.getName(),
            c2.getCode(), c2.getName(),
            prevComm.getDepartureTime(), nextComm.getArrivalTime()
        };
    }

    private Integer parseTimeSeconds(String timeStr) {
        if (timeStr == null) return null;
        String t = timeStr.trim();
        if (t.isEmpty() || t.equalsIgnoreCase("None") || t.equals("-")) return null;
        try {
            if (t.contains(":")) {
                String[] p = t.split(":");
                int h = Integer.parseInt(p[0].trim());
                int m = Integer.parseInt(p[1].trim());
                int s = (p.length > 2) ? Integer.parseInt(p[2].trim()) : 0;
                return h * 3600 + m * 60 + s;
            }
            String digits = t.replaceAll("[^0-9]", "");
            if (digits.isEmpty()) return null;
            int val = Integer.parseInt(digits);
            int h = val / 100;
            int m = val % 100;
            if (h >= 0 && h <= 24 && m >= 0 && m < 60) {
                return h * 3600 + m * 60;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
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

    public java.util.List<java.util.Map<String, Object>> searchTrainsByQuery(String query) {
        ensureCaches();
        if (query == null || query.trim().length() < 2) return java.util.Collections.emptyList();
        String q = query.trim().toUpperCase();
        java.util.List<java.util.Map<String, Object>> matches = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, java.util.List<TrainSchedule>> entry : scheduleCache.entrySet()) {
            java.util.List<TrainSchedule> stops = entry.getValue();
            if (stops == null || stops.isEmpty()) continue;
            String tNo = entry.getKey();
            String tName = stops.get(0).getTrainName() != null ? stops.get(0).getTrainName() : "";
            if (tNo.contains(q) || tName.toUpperCase().contains(q)) {
                String src = stops.get(0).getStationCode();
                String dst = stops.get(stops.size() - 1).getStationCode();
                java.util.Map<String, Object> item = new java.util.LinkedHashMap<>();
                item.put("trainNumber", tNo);
                item.put("trainName", tName);
                item.put("route", src + " to " + dst);
                matches.add(item);
                if (matches.size() >= 15) break;
            }
        }
        return matches;
    }

    public static class OvertakeEvent {
        public String id;
        public String message;
        public String stationCode;
        public String stationName;
        public double lat;
        public double lng;
        public String timeIst;
        public long timestampMs;
    }

    private final java.util.List<OvertakeEvent> recentOvertakes = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.Map<String, Long> overtakeCooldown = new java.util.concurrent.ConcurrentHashMap<>();
    private final com.fasterxml.jackson.databind.ObjectMapper overtakeMapper = new com.fasterxml.jackson.databind.ObjectMapper();

    @jakarta.annotation.PostConstruct
    public void initOvertakeStore() {
        try {
            java.io.File f = new java.io.File("data/overtakes.json");
            if (f.exists()) {
                OvertakeEvent[] saved = overtakeMapper.readValue(f, OvertakeEvent[].class);
                recentOvertakes.addAll(java.util.Arrays.asList(saved));
            }
        } catch (Exception ignored) {}
    }

    private synchronized void saveOvertakesToDisk() {
        try {
            java.io.File dir = new java.io.File("data");
            if (!dir.exists()) dir.mkdirs();
            overtakeMapper.writeValue(new java.io.File("data/overtakes.json"), recentOvertakes);
        } catch (Exception ignored) {}
    }

    public java.util.List<OvertakeEvent> getRecentOvertakes() {
        return recentOvertakes;
    }
}