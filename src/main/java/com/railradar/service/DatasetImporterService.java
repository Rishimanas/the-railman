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
import java.util.ArrayList;
import java.util.List;

@Service
public class DatasetImporterService {

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final PlatformTransactionManager txManager;

    @PersistenceContext
    private EntityManager entityManager;

    public DatasetImporterService(StationRepository stationRepo,
                                  TrainScheduleRepository scheduleRepo,
                                  PlatformTransactionManager txManager) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.txManager = txManager;
    }

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void importDataIfEmpty() {
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);
        txTemplate.executeWithoutResult(status -> {
            try {
                ObjectMapper mapper = new ObjectMapper();

                if (stationRepo.count() == 0) {
                    File stFile = new File("data/stations.json");
                    if (stFile.exists()) {
                        JsonNode root = mapper.readTree(stFile);
                        JsonNode features = root.has("features") ? root.get("features") : root;
                        List<Station> batch = new ArrayList<>(500);
                        int totalStations = 0;

                        for (JsonNode node : features) {
                            JsonNode props = node.has("properties") ? node.get("properties") : node;
                            JsonNode geom = node.get("geometry");

                            String code = props.path("code").asText("").trim();
                            String name = props.path("name").asText("").trim();
                            if (code.isEmpty() || name.isEmpty()) continue;

                            double lng = 0.0, lat = 0.0;
                            if (geom != null && geom.has("coordinates") && geom.get("coordinates").isArray()) {
                                lng = geom.get("coordinates").get(0).asDouble(0.0);
                                lat = geom.get("coordinates").get(1).asDouble(0.0);
                            } else {
                                lat = props.path("latitude").asDouble(props.path("lat").asDouble(0.0));
                                lng = props.path("longitude").asDouble(props.path("lng").asDouble(0.0));
                            }
                            if (lat == 0.0 && lng == 0.0) continue;

                            Station s = new Station();
                            s.setCode(code);
                            s.setName(name);
                            s.setLatitude(lat);
                            s.setLongitude(lng);
                            batch.add(s);

                            if (batch.size() >= 500) {
                                stationRepo.saveAll(batch);
                                stationRepo.flush();
                                entityManager.clear();
                                totalStations += batch.size();
                                batch.clear();
                            }
                        }
                        if (!batch.isEmpty()) {
                            stationRepo.saveAll(batch);
                            stationRepo.flush();
                            entityManager.clear();
                            totalStations += batch.size();
                        }
                        System.out.println("Imported Stations: " + totalStations);
                    }
                }

                if (scheduleRepo.count() == 0) {
                    File schedFile = new File("data/schedules.json");
                    if (schedFile.exists()) {
                        JsonFactory factory = new JsonFactory();
                        try (JsonParser parser = factory.createParser(schedFile)) {
                            if (parser.nextToken() == JsonToken.START_ARRAY) {
                                List<TrainSchedule> batch = new ArrayList<>(500);
                                int seq = 1;
                                String lastTrain = "";
                                int totalStops = 0;

                                while (parser.nextToken() == JsonToken.START_OBJECT) {
                                    String trainNo = "";
                                    String trainName = "";
                                    String stationCode = "";
                                    String arrival = "";
                                    String departure = "";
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
                                            default -> parser.skipChildren();
                                        }
                                    }

                                    if (trainNo.isEmpty() || stationCode.isEmpty()) continue;

                                    if (!trainNo.equals(lastTrain)) {
                                        seq = 1;
                                        lastTrain = trainNo;
                                    }

                                    TrainSchedule ts = new TrainSchedule();
                                    ts.setTrainNumber(trainNo);
                                    ts.setTrainName(trainName);
                                    ts.setStationCode(stationCode);
                                    ts.setArrivalTime(arrival);
                                    ts.setDepartureTime(departure);
                                    ts.setDayCount(day);
                                    ts.setStopSequence(seq++);
                                    batch.add(ts);

                                    if (batch.size() >= 500) {
                                        scheduleRepo.saveAll(batch);
                                        scheduleRepo.flush();
                                        entityManager.clear();
                                        totalStops += batch.size();
                                        batch.clear();
                                        Thread.sleep(20);
                                    }
                                }
                                if (!batch.isEmpty()) {
                                    scheduleRepo.saveAll(batch);
                                    scheduleRepo.flush();
                                    entityManager.clear();
                                    totalStops += batch.size();
                                }
                                System.out.println("Imported All Train Schedules: " + totalStops);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }
}