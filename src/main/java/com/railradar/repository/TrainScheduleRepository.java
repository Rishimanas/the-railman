package com.railradar.repository;

import com.railradar.model.TrainSchedule;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface TrainScheduleRepository extends JpaRepository<TrainSchedule, Long> {
    List<TrainSchedule> findByTrainNumberOrderByStopSequenceAsc(String trainNumber);
    List<TrainSchedule> findByStationCodeIn(List<String> stationCodes);
}
