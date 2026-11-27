package com.railradar.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railradar.model.Station;
import com.railradar.model.TrainSchedule;
import com.railradar.repository.StationRepository;
import com.railradar.repository.TrainScheduleRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

@Service
public class DatasetImporterService {

    private final StationRepository stationRepo;
    private final TrainScheduleRepository scheduleRepo;
    private final ObjectMapper mapper = new ObjectMapper();

    public DatasetImporterService(StationRepository stationRepo, TrainScheduleRepository scheduleRepo) {
        this.stationRepo = stationRepo;
        this.scheduleRepo = scheduleRepo;
    }

    @PostConstruct
    public void importDataIfEmpty() {
        try {
            if (stationRepo.count() == 0) {
                File stationFile = new File("data/stations.json");
                if (stationFile.exists()) {
                    JsonNode root = mapper.readTree(stationFile).path("features");
                    List<Station> batch = new ArrayList<>();
                    for (JsonNode node : root) {
                        JsonNode props = node.path("properties");
                        JsonNode coords = node.path("geometry").path("coordinates");
                        if (coords.isArray() && coords.size() == 2) {
                            String code = props.path("code").asText();
                            String name = props.path("name").asText();
                            double lng = coords.get(0).asDouble();
                            double lat = coords.get(1).asDouble();
                            if (!code.isEmpty()) {
                                batch.add(new Station(code, name, lat, lng));
                            }
                        }
                    }
                    stationRepo.saveAll(batch);
                    System.out.println("Imported Stations: " + batch.size());
                }
            }

            if (scheduleRepo.count() == 0) {
                File schedFile = new File("data/schedules.json");
                if (schedFile.exists()) {
                    JsonNode root = mapper.readTree(schedFile);
                    List<TrainSchedule> batch = new ArrayList<>();
                    int seq = 1;
                    String lastTrain = "";
                    for (JsonNode node : root) {
                        String trainNo = node.path("train_number").asText();
                        if (!trainNo.equals(lastTrain)) {
                            seq = 1;
                            lastTrain = trainNo;
                        }
                        TrainSchedule ts = new TrainSchedule();
                        ts.setTrainNumber(trainNo);
                        ts.setTrainName(node.path("train_name").asText());
                        ts.setStationCode(node.path("station_code").asText());
                        ts.setArrivalTime(node.path("arrival").asText());
                        ts.setDepartureTime(node.path("departure").asText());
                        ts.setDayCount(node.path("day").asInt(1));
                        ts.setStopSequence(seq++);
                        batch.add(ts);

                        if (batch.size() >= 2000) {
                            scheduleRepo.saveAll(batch);
                            batch.clear();
                        }
                    }
                    if (!batch.isEmpty()) scheduleRepo.saveAll(batch);
                    System.out.println("Imported All Train Schedules!");
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
