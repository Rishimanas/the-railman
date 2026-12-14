package com.railradar.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.util.*;

@Service
public class DatasetImporterService {

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final PlatformTransactionManager txManager;
    private final TrainDataPatchService patchService;
    private final LiveRadarService radarService;

    @PersistenceContext
    private EntityManager entityManager;

    public DatasetImporterService(StationRepository stationRepo,
                                  TrainScheduleRepository scheduleRepo,
                                  PlatformTransactionManager txManager,
                                  TrainDataPatchService patchService,
                                  LiveRadarService radarService) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.txManager = txManager;
        this.patchService = patchService;
        this.radarService = radarService;
    }

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void importDataIfEmpty() {
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);
        ObjectMapper mapper = new ObjectMapper();
        JsonFactory factory = mapper.getFactory();

        try {
            if (stationRepo.count() == 0) {
                File stFile = new File("data/stations.json");
                if (stFile.exists()) {
                    Set<String> seenCodes = new HashSet<>(12000);
                    List<Station> batch = new ArrayList<>(500);
                    int totalStations = 0;

                    try (JsonParser parser = factory.createParser(stFile)) {
                        while (parser.nextToken() != null) {
                            if (parser.currentToken() == JsonToken.FIELD_NAME && "features".equals(parser.getCurrentName())) {
                                parser.nextToken();
                                while (parser.nextToken() == JsonToken.START_OBJECT) {
                                    JsonNode feat = mapper.readTree(parser);
                                    JsonNode props = feat.path("properties");
                                    JsonNode coords = feat.path("geometry").path("coordinates");

                                    String code = props.path("code").asText("").trim().toUpperCase();
                                    String name = props.path("name").asText("").trim();
                                    double lng = (coords.isArray() && coords.size() >= 2) ? coords.get(0).asDouble(0.0) : 0.0;
                                    double lat = (coords.isArray() && coords.size() >= 2) ? coords.get(1).asDouble(0.0) : 0.0;

                                    if (!code.isEmpty() && !name.isEmpty() && seenCodes.add(code)) {
                                        Station s = new Station();
                                        s.setCode(code);
                                        s.setName(name);
                                        s.setLatitude(lat);
                                        s.setLongitude(lng);
                                        batch.add(s);

                                        if (batch.size() >= 500) {
                                            List<Station> chunk = new ArrayList<>(batch);
                                            batch.clear();
                                            txTemplate.executeWithoutResult(st -> {
                                                stationRepo.saveAll(chunk);
                                                stationRepo.flush();
                                                entityManager.clear();
                                            });
                                            totalStations += chunk.size();
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!batch.isEmpty()) {
                        List<Station> chunk = new ArrayList<>(batch);
                        txTemplate.executeWithoutResult(st -> {
                            stationRepo.saveAll(chunk);
                            stationRepo.flush();
                            entityManager.clear();
                        });
                        totalStations += chunk.size();
                    }
                    System.out.println("Imported Stations: " + totalStations);
                }
            }

            if (scheduleRepo.count() == 0) {
                File schedFile = new File("data/schedules.json");
                if (schedFile.exists()) {
                    Map<String, Integer> seqMap = new HashMap<>(15000);
                    List<TrainSchedule> batch = new ArrayList<>(500);
                    int totalStops = 0;

                    try (JsonParser parser = factory.createParser(schedFile)) {
                        if (parser.nextToken() == JsonToken.START_ARRAY) {
                            while (parser.nextToken() == JsonToken.START_OBJECT) {
                                String trainNo = "", trainName = "", stationCode = "", arrival = "", departure = "", runsOn = "MON,TUE,WED,THU,FRI,SAT,SUN";
                                int day = 1;

                                while (parser.nextToken() != JsonToken.END_OBJECT) {
                                    String field = parser.getCurrentName();
                                    parser.nextToken();
                                    if (field == null) continue;
                                    switch (field) {
                                        case "train_number" -> trainNo = parser.getValueAsString("");
                                        case "train_name" -> trainName = parser.getValueAsString("");
                                        case "station_code" -> stationCode = parser.getValueAsString("");
                                        case "arrival" -> arrival = parser.getValueAsString("");
                                        case "departure" -> departure = parser.getValueAsString("");
                                        case "day" -> day = parser.getValueAsInt(1);
                                        case "runs_on" -> runsOn = parser.getValueAsString("MON,TUE,WED,THU,FRI,SAT,SUN");
                                        default -> parser.skipChildren();
                                    }
                                }
                                String cleanTrain = trainNo.trim();
                                String cleanSt = stationCode.trim().toUpperCase();
                                if (!cleanTrain.isEmpty() && !cleanSt.isEmpty()) {
                                    int seq = seqMap.getOrDefault(cleanTrain, 0) + 1;
                                    seqMap.put(cleanTrain, seq);

                                    TrainSchedule ts = new TrainSchedule();
                                    ts.setTrainNumber(cleanTrain);
                                    ts.setTrainName(trainName.intern());
                                    ts.setStationCode(cleanSt);
                                    ts.setArrivalTime(arrival);
                                    ts.setDepartureTime(departure);
                                    ts.setDayCount(day);
                                    ts.setStopSequence(seq);
                                    ts.setRunsOn(runsOn.intern());
                                    batch.add(ts);

                                    if (batch.size() >= 500) {
                                        List<TrainSchedule> chunk = new ArrayList<>(batch);
                                        batch.clear();
                                        txTemplate.executeWithoutResult(st -> {
                                            scheduleRepo.saveAll(chunk);
                                            scheduleRepo.flush();
                                            entityManager.clear();
                                        });
                                        totalStops += chunk.size();
                                    }
                                }
                            }
                        }
                    }
                    if (!batch.isEmpty()) {
                        List<TrainSchedule> chunk = new ArrayList<>(batch);
                        txTemplate.executeWithoutResult(st -> {
                            scheduleRepo.saveAll(chunk);
                            scheduleRepo.flush();
                            entityManager.clear();
                        });
                        totalStops += chunk.size();
                    }
                    seqMap.clear();
                    System.out.println("Imported All 2026 NTES Train Schedules: " + totalStops);
                }
            }

            patchService.seedVerified2026Trains();
            patchService.patchLegacyTrains();
            radarService.syncDbTrainsIntoRamCache();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
