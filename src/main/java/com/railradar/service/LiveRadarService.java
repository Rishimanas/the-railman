package com.railradar.service;

import com.railradar.model.LiveTrainPositionDTO;
import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class LiveRadarService {

    public static class OvertakeEvent {
        public String id;
        public String eventType;
        public String message;
        public double lat;
        public double lng;
        public String timeIst;
    }

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final CrowdGpsService crowdGpsService;

    private final Map<String, Station> stationCache = new ConcurrentHashMap<>();
    private final Map<String, List<LiveTrainPositionDTO>> cachedBoundsResult = new ConcurrentHashMap<>();
    private final Map<String, Long> cachedBoundsTime = new ConcurrentHashMap<>();
    private final Map<String, List<TrainSchedule>> scheduleCache = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> stationToTrainsIndex = new ConcurrentHashMap<>();
    private final Map<String, Integer> liveDelayCache = new ConcurrentHashMap<>();
    private final java.util.Set<String> cancelledTrains = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final List<OvertakeEvent> overtakeEvents = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Double> prevTrainPairDiff = new ConcurrentHashMap<>();

    public LiveRadarService(StationRepository stationRepo,
                            TrainScheduleRepository scheduleRepo,
                            CrowdGpsService crowdGpsService) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.crowdGpsService = crowdGpsService;
    }

    @PostConstruct
    public void init() {
        refreshMemoryCaches();
    }

    public void syncDbTrainsIntoRamCache() {
        refreshMemoryCaches();
    }

    @Scheduled(fixedDelay = 45000)
    public void refreshMemoryCaches() {
        try {
            List<Station> allStations = stationRepo.findAll();
            if (!allStations.isEmpty() && allStations.size() != stationCache.size()) {
                for (Station s : allStations) {
                    if (s.getCode() != null) {
                        stationCache.put(s.getCode().toUpperCase(), s);
                    }
                }
            }

            long totalRows = scheduleRepo.count();
            if (totalRows > 0 && scheduleCache.isEmpty()) {
                List<TrainSchedule> allSchedules = scheduleRepo.findAll();
                Map<String, List<TrainSchedule>> grouped = new HashMap<>();
                Map<String, Set<String>> stIndex = new HashMap<>();

                for (TrainSchedule ts : allSchedules) {
                    if (ts.getTrainNumber() == null) continue;
                    grouped.computeIfAbsent(ts.getTrainNumber(), k -> new ArrayList<>()).add(ts);
                    if (ts.getStationCode() != null) {
                        stIndex.computeIfAbsent(ts.getStationCode().toUpperCase(), k -> ConcurrentHashMap.newKeySet())
                               .add(ts.getTrainNumber());
                    }
                }

                for (List<TrainSchedule> list : grouped.values()) {
                    list.sort(Comparator.comparingInt(TrainSchedule::getStopSequence));
                }

                scheduleCache.clear();
                scheduleCache.putAll(grouped);
                stationToTrainsIndex.clear();
                stationToTrainsIndex.putAll(stIndex);
            }
        } catch (Exception ignored) {
        }
    }

    public void reloadTrainIntoCache(String trainNumber) {
        if (trainNumber == null) return;
        String t = trainNumber.trim();
        List<TrainSchedule> stops = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(t);
        if (stops != null && !stops.isEmpty()) {
            scheduleCache.put(t, stops);
            for (TrainSchedule ts : stops) {
                if (ts.getStationCode() != null) {
                    stationToTrainsIndex.computeIfAbsent(ts.getStationCode().toUpperCase(), k -> ConcurrentHashMap.newKeySet()).add(t);
                }
            }
        }
    }

    public List<TrainSchedule> getStopsForTrain(String trainNumber) {
        if (trainNumber == null) return Collections.emptyList();
        if (scheduleCache.isEmpty()) refreshMemoryCaches();
        String t = trainNumber.trim();
        List<TrainSchedule> list = scheduleCache.get(t);
        if (list == null || list.isEmpty()) {
            list = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(t);
            if (list != null && !list.isEmpty()) {
                scheduleCache.put(t, list);
            }
        }
        return list != null ? list : Collections.emptyList();
    }

    public void updateTrainDelay(String trainNumber, int delayMinutes) {
        if (trainNumber != null) {
            liveDelayCache.put(trainNumber.trim(), Math.max(-60, Math.min(1440, delayMinutes)));
        }
    }

    public List<Map<String, String>> searchTrainsByNumberOrName(String query) {
        if (query == null || query.isBlank()) return Collections.emptyList();
        if (scheduleCache.isEmpty()) refreshMemoryCaches();
        String q = query.trim().toUpperCase();
        List<Map<String, String>> results = new ArrayList<>();
        for (Map.Entry<String, List<TrainSchedule>> entry : scheduleCache.entrySet()) {
            List<TrainSchedule> stops = entry.getValue();
            if (stops == null || stops.isEmpty()) continue;
            String tNo = entry.getKey();
            String tName = stops.get(0).getTrainName() != null ? stops.get(0).getTrainName() : "";
            if (tNo.toUpperCase().contains(q) || tName.toUpperCase().contains(q)) {
                TrainSchedule first = stops.get(0);
                TrainSchedule last = stops.get(stops.size() - 1);
                Map<String, String> item = new LinkedHashMap<>();
                item.put("trainNumber", tNo);
                item.put("trainName", tName);
                item.put("route", first.getStationCode() + " -> " + last.getStationCode());
                results.add(item);
                if (results.size() >= 20) break;
            }
        }
        return results;
    }

    public List<OvertakeEvent> getRecentOvertakes() {
        return new ArrayList<>(overtakeEvents);
    }

    public List<LiveTrainPositionDTO> getLiveTrainsInBounds(double minLat, double maxLat, double minLng, double maxLng) {
        String cacheKey = Math.round(minLat) + ":" + Math.round(maxLat) + ":" + Math.round(minLng) + ":" + Math.round(maxLng);
        long nowMs = System.currentTimeMillis();
        Long lastTs = cachedBoundsTime.get(cacheKey);
        if (lastTs != null && (nowMs - lastTs) < 10000L) {
            List<LiveTrainPositionDTO> cached = cachedBoundsResult.get(cacheKey);
            if (cached != null) return cached;
        }
        if (cachedBoundsResult.size() > 50) {
            cachedBoundsResult.clear();
            cachedBoundsTime.clear();
        }
        if (scheduleCache.isEmpty() || stationCache.isEmpty()) {
            refreshMemoryCaches();
        }

        Set<String> candidateTrains = new LinkedHashSet<>();
        double pad = 1.5;
        for (Station st : stationCache.values()) {
            if (st.getLatitude() >= (minLat - pad) && st.getLatitude() <= (maxLat + pad)
                    && st.getLongitude() >= (minLng - pad) && st.getLongitude() <= (maxLng + pad)) {
                Set<String> trainsAtSt = stationToTrainsIndex.get(st.getCode().toUpperCase());
                if (trainsAtSt != null) {
                    candidateTrains.addAll(trainsAtSt);
                }
            }
        }

        if (candidateTrains.size() < 200) { candidateTrains.addAll(scheduleCache.keySet()); }

        int nowSec = getCurrentIstSeconds();
        List<LiveTrainPositionDTO> liveList = new ArrayList<>();

        for (String trainNo : candidateTrains) {
            List<LiveTrainPositionDTO> rakes = calculateAllActiveRakes(trainNo, nowSec);
            for (LiveTrainPositionDTO pos : rakes) {
                if (pos.lat >= minLat && pos.lat <= maxLat && pos.lng >= minLng && pos.lng <= maxLng) {
                    liveList.add(pos);
                }
            }
            if (liveList.size() >= 650) break;
        }

        detectOvertakesAndCrossings(liveList);
        cachedBoundsResult.put(cacheKey, liveList);
        cachedBoundsTime.put(cacheKey, nowMs);
        return liveList;
    }

    public LiveTrainPositionDTO getSingleTrainLivePosition(String trainNumber) {
        return getSingleTrainLivePosition(trainNumber, null, null);
    }

    public LiveTrainPositionDTO getSingleTrainLivePosition(String trainNumber, Double userLat, Double userLng) {
        if (scheduleCache.isEmpty() || stationCache.isEmpty()) {
            refreshMemoryCaches();
        }
        List<LiveTrainPositionDTO> rakes = calculateAllActiveRakes(trainNumber, getCurrentIstSeconds());
        if (rakes == null || rakes.isEmpty()) return null;

        if (rakes.size() >= 2) {
            rakes.sort((a, b) -> Integer.compare(b.progressPercent, a.progressPercent));
            rakes.get(0).runInstanceLabel = "Yesterday";
            rakes.get(rakes.size() - 1).runInstanceLabel = "Today";
        } else if (rakes.get(0).progressPercent >= 50 && (rakes.get(0).runInstanceLabel == null || "Today".equals(rakes.get(0).runInstanceLabel))) {
            rakes.get(0).runInstanceLabel = "Yesterday";
        }

        if (userLat != null && userLng != null && rakes.size() > 1) {
            rakes.sort(Comparator.comparingDouble(r -> haversineKm(userLat, userLng, r.lat, r.lng)));
        }

        LiveTrainPositionDTO primary = rakes.get(0);
        primary.activeRakes = new java.util.ArrayList<>();
        for (LiveTrainPositionDTO r : rakes) {
            if (r == primary) continue;
            r.activeRakes = null;
            primary.activeRakes.add(r);
        }
        return primary;
    }

    private int getCurrentIstSeconds() {
        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        return nowIst.getHour() * 3600 + nowIst.getMinute() * 60 + nowIst.getSecond();
    }

    private String buildRelativeDayLabel(LocalDate originDate, LocalDate todayIst) {
        long diff = ChronoUnit.DAYS.between(originDate, todayIst);
        if (diff == 0) return "Today";
        if (diff == 1) return "Yesterday";
        if (diff == 2) return "2 Days Ago";
        return originDate.getDayOfWeek().name().substring(0, 3);
    }

    private List<LiveTrainPositionDTO> calculateAllActiveRakes(String trainNumber, int nowSec) {
                if (trainNumber == null || trainNumber.trim().isEmpty()) return java.util.Collections.emptyList();
        String tnClean = trainNumber.trim();
        if (tnClean.startsWith("0") || cancelledTrains.contains(tnClean)) {
            return java.util.Collections.emptyList();
        }
        List<TrainSchedule> allStops = scheduleCache.get(trainNumber);
        if (allStops == null || allStops.isEmpty()) {
            allStops = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(trainNumber);
            if (allStops != null && !allStops.isEmpty()) {
                scheduleCache.put(trainNumber, allStops);
            }
        }
        if (allStops == null || allStops.size() < 2) return Collections.emptyList();

        LocalDate todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        CrowdGpsService.FusedCrowdLocation crowd = crowdGpsService.getFusedLocation(trainNumber);
        if (crowd != null) {
            LiveTrainPositionDTO cDto = buildFromCrowdGps(trainNumber, allStops, crowd);
            if (cDto == null) { /* GPS off-route, fallback to schedule+delay */ }
            cDto.runInstanceLabel = "Today";
            cDto.originDayName = todayIst.getDayOfWeek().name().substring(0, 3);
            return List.of(cDto);
        }

        int delayMins = liveDelayCache.getOrDefault(trainNumber, 0);
        int n = allStops.size();

        Integer[] rawArr = new Integer[n];
        Integer[] rawDep = new Integer[n];
        Integer[] anchorSec = new Integer[n];

        for (int i = 0; i < n; i++) {
            rawArr[i] = parseTimeSeconds(allStops.get(i).getArrivalTime());
            rawDep[i] = parseTimeSeconds(allStops.get(i).getDepartureTime());
            anchorSec[i] = (rawDep[i] != null) ? rawDep[i] : rawArr[i];
        }

        int lastKnown = -1;
        for (int i = 0; i < n; i++) {
            if (anchorSec[i] != null) {
                if (lastKnown != -1 && i - lastKnown > 1) {
                    int startT = anchorSec[lastKnown];
                    int endT = anchorSec[i];
                    int span = (endT >= startT) ? (endT - startT) : ((86400 - startT) + endT);
                    int steps = i - lastKnown;
                    for (int k = 1; k < steps; k++) {
                        anchorSec[lastKnown + k] = (startT + (span * k) / steps) % 86400;
                    }
                }
                lastKnown = i;
            }
        }

        long[] cumArr = new long[n];
        long[] cumDep = new long[n];
        Arrays.fill(cumArr, -1L);
        Arrays.fill(cumDep, -1L);

        int dayOffset = 0;
        long prevTime = -1;
        for (int i = 0; i < n; i++) {
            Integer a = rawArr[i] != null ? rawArr[i] : anchorSec[i];
            Integer d = rawDep[i] != null ? rawDep[i] : anchorSec[i];
            if (a == null && d == null) continue;

            long tA = (a != null ? a : d) + dayOffset * 86400L;
            if (prevTime != -1 && tA + 7200 < prevTime) {
                dayOffset++;
                tA += 86400L;
            }
            prevTime = tA;

            long tD = (d != null ? d : a) + dayOffset * 86400L;
            if (tD + 7200 < prevTime) {
                dayOffset++;
                tD += 86400L;
            }
            prevTime = tD;

            cumArr[i] = tA;
            cumDep[i] = tD;
        }

        int maxJourneyDays = Math.max(1, dayOffset + 1);
        long effectiveNowBase = nowSec - (delayMins * 60L);
        List<LiveTrainPositionDTO> activeInstances = new ArrayList<>();
        Set<String> seenLabels = new HashSet<>();

        for (int runDayShift = 0; runDayShift <= maxJourneyDays; runDayShift++) {
            long queryTime = effectiveNowBase + runDayShift * 86400L;
            if (queryTime < 0) continue;

            LiveTrainPositionDTO matchedRake = null;

            long firstDepSec = cumDep[0];
            long lastArrSec = (cumArr[n - 1] != -1) ? cumArr[n - 1] : cumDep[n - 1];

            // Rule A: Ready to depart from source (10 min / 600s before departure)
            if (matchedRake == null && firstDepSec != -1 && queryTime >= (firstDepSec - 3600) && queryTime < firstDepSec && isTrainRunningToday(trainNumber, runDayShift + 1, allStops.get(0).getRunsOn())) {
                TrainSchedule originSt = allStops.get(0);
                Station src = stationCache.get(originSt.getStationCode().toUpperCase());
                if (src != null) {
                    LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
                    dto.trainNumber = trainNumber;
                    dto.trainName = allStops.get(0).getTrainName();
                    dto.lat = src.getLatitude();
                    dto.lng = src.getLongitude();
                    dto.speedKmph = 0;
                    dto.crossingStationCode = src.getCode();
                    dto.crossingStationName = src.getName();
                    dto.crossingDistanceKm = 0.0;
                    dto.crossingStatus = "Ready to depart from " + src.getName();
                    dto.nearestStationCode = src.getCode();
                    dto.nearestStationName = src.getName();
                    LocalDate rOriginDate = todayIst.minusDays(runDayShift); dto.runInstanceLabel = (runDayShift == 0) ? "Today" : ((runDayShift == 1) ? "Yesterday" : rOriginDate.getDayOfWeek().name().substring(0, 3)); dto.originDayName = rOriginDate.getDayOfWeek().name().substring(0, 3);
                    dto.delayMinutes = delayMins;
                    dto.liveSource = (delayMins > 0) ? ("Running " + delayMins + "m late") : (delayMins < 0 ? ("Early " + Math.abs(delayMins) + "m") : "On Time");
                    dto.onboardCount = 0;
                    matchedRake = dto;
                }
            }

            // Rule B: Arrived at destination (persist for 3 hours / 10800s, then disappear)
            if (matchedRake == null && lastArrSec != -1 && queryTime >= lastArrSec && queryTime <= (lastArrSec + 10800) && isTrainRunningToday(trainNumber, runDayShift + 1, allStops.get(n - 1).getRunsOn())) {
                TrainSchedule destSt = allStops.get(n - 1);
                Station dst = stationCache.get(destSt.getStationCode().toUpperCase());
                if (dst != null) {
                    long actualArrSec = (lastArrSec + delayMins * 60L) % 86400L;
                    if (actualArrSec < 0) actualArrSec += 86400L;
                    String arrTimeStr = String.format("%02d:%02d", actualArrSec / 3600L, (actualArrSec % 3600L) / 60L);

                    LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
                    dto.trainNumber = trainNumber;
                    dto.trainName = allStops.get(0).getTrainName();
                    dto.lat = dst.getLatitude();
                    dto.lng = dst.getLongitude();
                    dto.speedKmph = 0;
                    dto.crossingStationCode = dst.getCode();
                    dto.crossingStationName = dst.getName();
                    dto.crossingDistanceKm = 0.0;
                    dto.speedKmph = 0; dto.crossingStatus = "Arrived " + dst.getName() + " at " + arrTimeStr;
                    dto.nearestStationCode = dst.getCode();
                    dto.nearestStationName = dst.getName();
                    LocalDate rOriginDate = todayIst.minusDays(runDayShift); dto.runInstanceLabel = (runDayShift == 0) ? "Today" : ((runDayShift == 1) ? "Yesterday" : rOriginDate.getDayOfWeek().name().substring(0, 3)); dto.originDayName = rOriginDate.getDayOfWeek().name().substring(0, 3);
                    dto.delayMinutes = delayMins;
                    dto.liveSource = (delayMins > 0) ? ("Running " + delayMins + "m late") : (delayMins < 0 ? ("Early " + Math.abs(delayMins) + "m") : "On Time");
                    dto.onboardCount = 0;
                    matchedRake = dto;
                }
            }

            for (int i = 0; i < n; i++) {
                if (cumArr[i] != -1 && cumDep[i] != -1 && cumDep[i] > cumArr[i]) {
                    if (queryTime >= cumArr[i] && queryTime <= cumDep[i]) {
                        int inferredDay = (int) (cumArr[i] / 86400L) + 1;
                        if (!isTrainRunningToday(trainNumber, runDayShift + 1, allStops.get(i).getRunsOn())) break;
                        Station platformSt = stationCache.get(allStops.get(i).getStationCode().toUpperCase());
                        if (platformSt == null) continue;

                        LocalDate originDate = todayIst.minusDays(Math.max(0, inferredDay - 1));
                        String relLabel = buildRelativeDayLabel(originDate, todayIst);
                        if (!seenLabels.add(relLabel)) break;

                        String[] commSection = findCommercialSection(allStops, i, platformSt, platformSt);
                        LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
                        dto.trainNumber = allStops.get(i).getTrainNumber();
                        dto.trainName = allStops.get(i).getTrainName();
                        dto.lat = platformSt.getLatitude();
                        dto.lng = platformSt.getLongitude();
                        dto.crossingStationCode = platformSt.getCode();
                        dto.crossingStationName = platformSt.getName();
                        dto.crossingDistanceKm = 0.0;
                        dto.crossingStatus = "Standing at " + platformSt.getName();
                        dto.nearestStationCode = platformSt.getCode();
                        dto.nearestStationName = platformSt.getName();
                        dto.distanceKm = 0.0;
                        dto.sectionFromCode = commSection[0];
                        dto.sectionFromName = commSection[1];
                        dto.sectionToCode = commSection[2];
                        dto.sectionToName = commSection[3];
                        dto.lastDeparture = commSection[4];
                        dto.nextArrival = commSection[5];
                        dto.delayMinutes = delayMins;
                        dto.liveSource = (delayMins > 0) ? ("Running " + delayMins + "m late") : (delayMins < 0 ? ("Early " + Math.abs(delayMins) + "m") : "On Time");
                        dto.onboardCount = 0;
                        dto.speedKmph = 0;
                        dto.runInstanceLabel = relLabel;
                        dto.originDayName = originDate.getDayOfWeek().name().substring(0, 3);
                        dto.progressPercent = (int) Math.round((i * 100.0) / Math.max(1, n - 1));
                        matchedRake = dto;
                        break;
                    }
                }
            }

            if (matchedRake == null) {
                for (int i = 0; i < n - 1; i++) {
                    long segStart = cumDep[i];
                    long segEnd = cumArr[i + 1];
                    if (segStart == -1 || segEnd == -1 || segEnd < segStart) continue;

                    if (queryTime >= segStart && queryTime <= segEnd) {
                        int inferredDay = (int) (segStart / 86400L) + 1;
                        if (!isTrainRunningToday(trainNumber, runDayShift + 1, allStops.get(i).getRunsOn())) break;

                        Station s1 = stationCache.get(allStops.get(i).getStationCode().toUpperCase());
                        Station s2 = stationCache.get(allStops.get(i + 1).getStationCode().toUpperCase());
                        if (s1 == null || s2 == null) continue;

                        LocalDate originDate = todayIst.minusDays(Math.max(0, inferredDay - 1));
                        String relLabel = buildRelativeDayLabel(originDate, todayIst);
                        if (!seenLabels.add(relLabel)) break;

                        long segDurationSec = segEnd - segStart;
                        double rawProgress = (segDurationSec == 0) ? 0.5 : (double) (queryTime - segStart) / segDurationSec;
                        double progress = rawProgress;
                        if (isScheduledHalt(allStops.get(i)) && rawProgress < 0.18) {
                            progress = rawProgress * (0.72 + 1.55 * rawProgress);
                        } else if (isScheduledHalt(allStops.get(i + 1)) && rawProgress > 0.82) {
                            double rem = 1.0 - rawProgress;
                            progress = 1.0 - rem * (0.72 + 1.55 * rem);
                        }

                        double lat = s1.getLatitude() + (s2.getLatitude() - s1.getLatitude()) * progress;
                        double lng = s1.getLongitude() + (s2.getLongitude() - s1.getLongitude()) * progress;

                        double segDistKm = haversineKm(s1.getLatitude(), s1.getLongitude(), s2.getLatitude(), s2.getLongitude());
                        int estSpeedKmph = (segDurationSec > 60)
                                ? (int) Math.min(130, Math.max(38, Math.round((segDistKm * 1.16) / (segDurationSec / 3600.0))))
                                : 65;

                        Station crossingSt = findExactCrossingStation(lat, lng, s1);
                        double crossDist = Math.round(haversineKm(lat, lng, crossingSt.getLatitude(), crossingSt.getLongitude()) * 10.0) / 10.0;
                        double distFromPrev = Math.round(haversineKm(lat, lng, s1.getLatitude(), s1.getLongitude()) * 10.0) / 10.0;

                        double distToNext = Math.round(haversineKm(lat, lng, s2.getLatitude(), s2.getLongitude()) * 10.0) / 10.0;
                        String opStatus;
                        if (distFromPrev <= 2.5 && isScheduledHalt(allStops.get(i))) {
                            opStatus = "Departed from " + s1.getName() + " · " + distToNext + " km to " + s2.getName();
                        } else {
                            opStatus = distToNext + " km to " + s2.getName();
                        }

                        String[] commSection = findCommercialSection(allStops, i, s1, s2);

                        LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
                        dto.trainNumber = allStops.get(i).getTrainNumber();
                        dto.trainName = allStops.get(i).getTrainName();
                        dto.lat = lat;
                        dto.lng = lng;
                        dto.crossingStationCode = crossingSt.getCode();
                        dto.crossingStationName = crossingSt.getName();
                        dto.crossingDistanceKm = crossDist;
                        dto.crossingStatus = opStatus;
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
                        dto.liveSource = (delayMins > 0) ? ("Running " + delayMins + "m late") : (delayMins < 0 ? ("Early " + Math.abs(delayMins) + "m") : "On Time");
                        dto.onboardCount = 0;
                        dto.speedKmph = estSpeedKmph;
                        dto.bearingDeg = calculateBearingDeg(s1.getLatitude(), s1.getLongitude(), s2.getLatitude(), s2.getLongitude());
                        dto.runInstanceLabel = relLabel;
                        dto.originDayName = originDate.getDayOfWeek().name().substring(0, 3);
                        dto.progressPercent = (int) Math.round(((i + progress) * 100.0) / Math.max(1, n - 1));
                        matchedRake = dto;
                        break;
                    }
                }
            }

            if (matchedRake != null) {
                activeInstances.add(matchedRake);
            }
        }
        return activeInstances;
    }

    private Integer parseTimeSeconds(String rawTime) {
        if (rawTime == null) return null;
        String t = rawTime.trim();
        if (t.isEmpty() || t.equalsIgnoreCase("None") || t.equals("-")) return null;
        try {
            if (t.contains(":")) {
                String[] parts = t.split(":");
                int h = Integer.parseInt(parts[0].trim());
                int m = Integer.parseInt(parts[1].trim());
                int s = (parts.length > 2) ? Integer.parseInt(parts[2].trim()) : 0;
                return (h % 24) * 3600 + m * 60 + s;
            }
            String digits = t.replaceAll("[^0-9]", "");
            if (digits.isEmpty()) return null;
            int val = Integer.parseInt(digits);
            if (val >= 0 && val <= 4320) {
                return (val % 1440) * 60;
            }
            int h = val / 100;
            int m = val % 100;
            if (h >= 0 && h <= 24 && m >= 0 && m < 60) {
                return (h % 24) * 3600 + m * 60;
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isTrainRunningToday(String trainNumber, int dayCount, String scheduleRunsOn) {
        if (scheduleRunsOn == null || scheduleRunsOn.isBlank()) return true;
        String rd = scheduleRunsOn.trim().toUpperCase();
        if (rd.contains("DAILY") || rd.contains("ALL") || rd.equals("1111111") || rd.equals("1234567")) return true;

        LocalDate todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        LocalDate originDate = todayIst.minusDays(Math.max(0, dayCount - 1));
        java.time.DayOfWeek dow = originDate.getDayOfWeek();
        int dayNum = dow.getValue();
        String shortDay = dow.name().substring(0, 3);

        if (rd.matches("[01]{7}")) return rd.charAt(dayNum - 1) == '1';
        if (rd.matches("[1-7,\\s]+")) return rd.contains(String.valueOf(dayNum));
        if (rd.contains(shortDay)) return true;

        String[] tokens = rd.split("[,\\s/]+");
        if (tokens.length == 7) {
            String t = tokens[dayNum - 1];
            return !t.equals("-") && !t.equals("0") && !t.equals("N") && !t.isEmpty();
        }
        return true;
    }

    private boolean isScheduledHalt(TrainSchedule s) {
        if (s == null) return false;
        String a = s.getArrivalTime();
        String d = s.getDepartureTime();
        if (a == null || a.isBlank() || "None".equalsIgnoreCase(a)) return true;
        if (d == null || d.isBlank() || "None".equalsIgnoreCase(d)) return true;
        return !a.trim().equals(d.trim());
    }

    private Station findExactCrossingStation(double lat, double lng, Station fallback) {
        Station best = fallback;
        double bestDist = (fallback != null) ? haversineKm(lat, lng, fallback.getLatitude(), fallback.getLongitude()) : Double.MAX_VALUE;
        for (Station st : stationCache.values()) {
            if (Math.abs(st.getLatitude() - lat) > 0.35 || Math.abs(st.getLongitude() - lng) > 0.35) continue;
            double d = haversineKm(lat, lng, st.getLatitude(), st.getLongitude());
            if (d < bestDist) {
                bestDist = d;
                best = st;
            }
        }
        return best;
    }

    private String[] findCommercialSection(List<TrainSchedule> stops, int idx, Station s1, Station s2) {
        int prevHalt = idx;
        while (prevHalt > 0 && !isScheduledHalt(stops.get(prevHalt))) prevHalt--;
        int nextHalt = Math.min(stops.size() - 1, idx + 1);
        while (nextHalt < stops.size() - 1 && !isScheduledHalt(stops.get(nextHalt))) nextHalt++;
        TrainSchedule pStop = stops.get(prevHalt);
        TrainSchedule nStop = stops.get(nextHalt);
        Station pSt = stationCache.get(pStop.getStationCode().toUpperCase());
        Station nSt = stationCache.get(nStop.getStationCode().toUpperCase());
        return new String[]{
            pStop.getStationCode(),
            pSt != null ? pSt.getName() : pStop.getStationCode(),
            nStop.getStationCode(),
            nSt != null ? nSt.getName() : nStop.getStationCode(),
            pStop.getDepartureTime(),
            nStop.getArrivalTime()
        };
    }

    private LiveTrainPositionDTO buildFromCrowdGps(String trainNumber, List<TrainSchedule> stops, CrowdGpsService.FusedCrowdLocation crowd) {
        TrainSchedule first = stops.get(0);
        TrainSchedule last = stops.get(stops.size() - 1);
        Station firstSt = stationCache.get(first.getStationCode().toUpperCase());
        Station lastSt = stationCache.get(last.getStationCode().toUpperCase());
        Station nearest = findExactCrossingStation(crowd.lat, crowd.lng, firstSt);
        double dist = nearest != null ? Math.round(haversineKm(crowd.lat, crowd.lng, nearest.getLatitude(), nearest.getLongitude()) * 10.0) / 10.0 : 0.0;

        LiveTrainPositionDTO dto = new LiveTrainPositionDTO();
        dto.trainNumber = trainNumber;
        dto.trainName = first.getTrainName();
        dto.lat = crowd.lat;
        dto.lng = crowd.lng;
        dto.crossingStationCode = nearest != null ? nearest.getCode() : first.getStationCode();
        dto.crossingStationName = nearest != null ? nearest.getName() : (firstSt != null ? firstSt.getName() : first.getStationCode());
        dto.crossingDistanceKm = dist;
        dto.crossingStatus = "Live Crowd GPS near " + dto.crossingStationName;
        dto.nearestStationCode = dto.crossingStationCode;
        dto.nearestStationName = dto.crossingStationName;
        dto.distanceKm = dist;
        dto.sectionFromCode = first.getStationCode();
        dto.sectionFromName = firstSt != null ? firstSt.getName() : first.getStationCode();
        dto.sectionToCode = last.getStationCode();
        dto.sectionToName = lastSt != null ? lastSt.getName() : last.getStationCode();
        dto.lastDeparture = first.getDepartureTime();
        dto.nextArrival = last.getArrivalTime();
        dto.delayMinutes = liveDelayCache.getOrDefault(trainNumber, 0);
        dto.liveSource = "Live Crowd GPS";
        dto.onboardCount = 1;
        dto.speedKmph = 70;
        dto.progressPercent = 50;
        return dto;
    }

    private void detectOvertakesAndCrossings(List<LiveTrainPositionDTO> trains) {
        if (trains == null || trains.size() < 2) return;
        int limit = Math.min(trains.size(), 90);
        String timeStr = ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).format(DateTimeFormatter.ofPattern("hh:mm a"));

        for (int i = 0; i < limit; i++) {
            LiveTrainPositionDTO a = trains.get(i);
            for (int j = i + 1; j < limit; j++) {
                LiveTrainPositionDTO b = trains.get(j);
                if (a.trainNumber.equals(b.trainNumber)) continue;
                double d = haversineKm(a.lat, a.lng, b.lat, b.lng);
                if (d <= 1.8) {
                    String pairKey = a.trainNumber.compareTo(b.trainNumber) < 0 ? a.trainNumber + "_" + b.trainNumber : b.trainNumber + "_" + a.trainNumber;
                    Double prevD = prevTrainPairDiff.put(pairKey, d);
                    if (prevD == null || prevD > 2.0) {
                        double bearingDiff = Math.abs(a.bearingDeg - b.bearingDeg);
                        if (bearingDiff > 180) bearingDiff = 360 - bearingDiff;
                        boolean isCrossing = bearingDiff > 115;

                        OvertakeEvent oe = new OvertakeEvent();
                        oe.id = pairKey + "_" + (System.currentTimeMillis() / 60000);
                        oe.eventType = isCrossing ? "CROSSING" : "OVERTAKE";
                        oe.message = isCrossing
                                ? "CROSSING: " + a.trainNumber + " (" + a.trainName + ") crosses " + b.trainNumber + " (" + b.trainName + ") near " + a.crossingStationName
                                : "OVERTAKE: " + a.trainNumber + " (" + a.trainName + ") & " + b.trainNumber + " (" + b.trainName + ") near " + a.crossingStationName;
                        oe.lat = a.lat;
                        oe.lng = a.lng;
                        oe.timeIst = timeStr;
                        overtakeEvents.add(0, oe);
                        if (overtakeEvents.size() > 40) overtakeEvents.remove(overtakeEvents.size() - 1);
                    }
                }
            }
        }
    }

    private double calculateBearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double y = Math.sin(Math.toRadians(lon2 - lon1)) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
                - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.cos(Math.toRadians(lon2 - lon1));
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }
        public int applyBulkDelays(java.util.Map<String, Integer> delays) {
        if (delays == null || delays.isEmpty()) return 0;
        int count = 0;
        for (java.util.Map.Entry<String, Integer> e : delays.entrySet()) {
            String tn = e.getKey() != null ? e.getKey().trim() : "";
            Integer val = e.getValue();
            if (tn.isEmpty() || val == null) continue;
            if (val == -999) {
                cancelledTrains.add(tn);
                liveDelayCache.remove(tn);
                count++;
            } else if (val >= -60 && val <= 480) {
                cancelledTrains.remove(tn);
                liveDelayCache.put(tn, val);
                count++;
            }
        }
        return count;
    }
}