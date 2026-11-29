package com.railradar.service;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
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

    @PersistenceContext
    private EntityManager entityManager;

    public DatasetImporterService(StationRepository stationRepo,
                                  TrainScheduleRepository scheduleRepo,
                                  PlatformTransactionManager txManager,
                                  TrainDataPatchService patchService) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
        this.txManager = txManager;
        this.patchService = patchService;
    }

    @Async
    @EventListener(ApplicationReadyEvent.class)
    public void importDataIfEmpty() {
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);
        JsonFactory factory = new JsonFactory();

        try {
            if (stationRepo.count() == 0) {
                File stFile = new File("data/stations.json");
                if (stFile.exists()) {
                    List<Station> batch = new ArrayList<>(500);
                    int totalStations = 0;

                    try (JsonParser parser = factory.createParser(stFile)) {
                        while (parser.nextToken() != null) {
                            if (parser.currentToken() == JsonToken.FIELD_NAME && "code".equals(parser.getCurrentName())) {
                                // Handled via object scan below
                            }
                            if (parser.currentToken() == JsonToken.START_OBJECT) {
                                String code = "", name = "";
                                double lat = 0.0, lng = 0.0;
                                while (parser.nextToken() != JsonToken.END_OBJECT) {
                                    String f = parser.getCurrentName();
                                    parser.nextToken();
                                    if (f == null) continue;
                                    switch (f) {
                                        case "code" -> code = parser.getValueAsString("");
                                        case "name" -> name = parser.getValueAsString("");
                                        case "latitude", "lat" -> lat = parser.getValueAsDouble(0.0);
                                        case "longitude", "lng" -> lng = parser.getValueAsDouble(0.0);
                                        case "coordinates" -> {
                                            if (parser.currentToken() == JsonToken.START_ARRAY) {
                                                if (parser.nextToken() != JsonToken.END_ARRAY) lng = parser.getValueAsDouble(0.0);
                                                if (parser.nextToken() != JsonToken.END_ARRAY) lat = parser.getValueAsDouble(0.0);
                                                while (parser.currentToken() != JsonToken.END_ARRAY) parser.nextToken();
                                            }
                                        }
                                        case "properties", "geometry" -> {
                                            if (parser.currentToken() == JsonToken.START_OBJECT) {
                                                while (parser.nextToken() != JsonToken.END_OBJECT) {
                                                    String sub = parser.getCurrentName();
                                                    parser.nextToken();
                                                    if ("code".equals(sub)) code = parser.getValueAsString("");
                                                    else if ("name".equals(sub)) name = parser.getValueAsString("");
                                                    else if ("coordinates".equals(sub) && parser.currentToken() == JsonToken.START_ARRAY) {
                                                        if (parser.nextToken() != JsonToken.END_ARRAY) lng = parser.getValueAsDouble(0.0);
                                                        if (parser.nextToken() != JsonToken.END_ARRAY) lat = parser.getValueAsDouble(0.0);
                                                        while (parser.currentToken() != JsonToken.END_ARRAY) parser.nextToken();
                                                    } else parser.skipChildren();
                                                }
                                            }
                                        }
                                        default -> parser.skipChildren();
                                    }
                                }
                                if (!code.isEmpty() && !name.isEmpty()) {
                                    Station s = new Station();
                                    s.setCode(code.trim());
                                    s.setName(name.trim());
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
                    Map<String, Integer> seqMap = new HashMap<>(12000);
                    List<TrainSchedule> batch = new ArrayList<>(500);
                    int totalStops = 0;

                    try (JsonParser parser = factory.createParser(schedFile)) {
                        if (parser.nextToken() == JsonToken.START_ARRAY) {
                            while (parser.nextToken() == JsonToken.START_OBJECT) {
                                String trainNo = "", trainName = "", stationCode = "", arrival = "", departure = "";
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
                                if (!trainNo.isEmpty() && !stationCode.isEmpty()) {
                                    int seq = seqMap.getOrDefault(trainNo, 0) + 1;
                                    seqMap.put(trainNo, seq);

                                    TrainSchedule ts = new TrainSchedule();
                                    ts.setTrainNumber(trainNo);
                                    ts.setTrainName(trainName);
                                    ts.setStationCode(stationCode);
                                    ts.setArrivalTime(arrival);
                                    ts.setDepartureTime(departure);
                                    ts.setDayCount(day);
                                    ts.setStopSequence(seq);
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
                    System.out.println("Imported All Train Schedules: " + totalStops);
                    patchService.patchLegacyTrains();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}