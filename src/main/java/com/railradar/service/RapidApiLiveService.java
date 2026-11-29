package com.railradar.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RapidApiLiveService {

    private final LiveRadarService radarService;
    private final TrainScheduleRepository scheduleRepo;
    private final StationRepository stationRepo;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    @Value("${RAILRADAR_API_KEY:}")
    private String apiKey;

    private final Map<String, Long> lastFetchedEpoch = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_SECONDS = 300;

    public RapidApiLiveService(LiveRadarService radarService,
                               TrainScheduleRepository scheduleRepo,
                               StationRepository stationRepo) {
        this.radarService = radarService;
        this.scheduleRepo = scheduleRepo;
        this.stationRepo = stationRepo;
    }

    public void syncLiveStatusIfNeeded(String trainNumber) {
        String cleanNo = trainNumber.trim();
        if (apiKey == null || apiKey.isBlank()) {
            return;
        }

        // 1. Auto-discover & persist 2026 route in H2 if train is not in base dataset
        if (scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(cleanNo).isEmpty()) {
            fetchAndCache2026Schedule(cleanNo);
        }

        // 2. Sync live delay every 5 minutes
        long now = Instant.now().getEpochSecond();
        Long last = lastFetchedEpoch.get(cleanNo);
        if (last != null && (now - last) < CACHE_TTL_SECONDS) {
            return;
        }

        Integer detectedDelay = fetchRailRadarLiveDelay(cleanNo);
        if (detectedDelay != null) {
            radarService.updateTrainDelay(cleanNo, detectedDelay);
            lastFetchedEpoch.put(cleanNo, now);
            System.out.println("[RAILRADAR 2026 SYNC] Train " + cleanNo + " -> Delay: " + detectedDelay + " mins");
        }
    }

    private void fetchAndCache2026Schedule(String trainNumber) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.railradar.in/v1/legacy/trains/" + trainNumber + "?dataType=static"))
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(8))
                    .GET()
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                System.out.println("[RAILRADAR SCHEDULE] HTTP " + res.statusCode() + " for " + trainNumber);
                return;
            }

            JsonNode root = mapper.readTree(res.body());
            JsonNode data = root.path("data");
            JsonNode trainNode = data.has("train") ? data.path("train") : data;
            String trainName = trainNode.path("trainName").asText(
                    trainNode.path("name").asText("Train " + trainNumber + " (2026)")).trim();

            JsonNode routeArray = data.has("route") ? data.path("route")
                    : (data.has("stops") ? data.path("stops") : data.path("stations"));

            if (!routeArray.isArray() || routeArray.isEmpty()) {
                return;
            }

            List<TrainSchedule> discovered = new ArrayList<>();
            int seq = 1;
            for (JsonNode stop : routeArray) {
                String stCode = stop.path("stationCode").asText(
                        stop.path("code").asText(stop.path("station_code").asText(""))).trim();
                if (stCode.isEmpty() || stationRepo.findById(stCode).isEmpty()) {
                    continue;
                }

                String arr = stop.path("arrivalTime").asText(
                        stop.path("arrival").asText(stop.path("scheduledArrival").asText("None"))).trim();
                String dep = stop.path("departureTime").asText(
                        stop.path("departure").asText(stop.path("scheduledDeparture").asText("None"))).trim();
                int day = stop.path("day").asInt(stop.path("dayCount").asInt(1));

                TrainSchedule ts = new TrainSchedule();
                ts.setTrainNumber(trainNumber);
                ts.setTrainName(trainName);
                ts.setStationCode(stCode);
                ts.setArrivalTime(seq == 1 || arr.isEmpty() ? "None" : arr);
                ts.setDepartureTime(dep.isEmpty() ? "None" : dep);
                ts.setDayCount(Math.max(1, day));
                ts.setStopSequence(seq++);
                discovered.add(ts);
            }

            if (discovered.size() >= 2) {
                scheduleRepo.saveAll(discovered);
                System.out.println("[RAILRADAR 2026 CACHE] Saved " + discovered.size() + " stops for " + trainNumber + " (" + trainName + ")");
            }
        } catch (Exception e) {
            System.out.println("[RAILRADAR SCHEDULE ERROR] " + trainNumber + ": " + e.getMessage());
        }
    }

    private Integer fetchRailRadarLiveDelay(String trainNumber) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.railradar.in/v1/trains/" + trainNumber + "/live"))
                    .header("Authorization", "Bearer " + apiKey.trim())
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(6))
                    .GET()
                    .build();

            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                return null;
            }

            JsonNode data = mapper.readTree(res.body()).path("data");
            if (data.has("delayMinutes")) return data.get("delayMinutes").asInt();
            if (data.has("delay")) return data.get("delay").asInt();
            if (data.path("liveData").has("delayMinutes")) return data.path("liveData").get("delayMinutes").asInt();
        } catch (Exception ignored) {
        }
        return null;
    }
}