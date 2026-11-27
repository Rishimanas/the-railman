package com.railradar.service;

import com.railradar.model.TrainSchedule;
import com.railradar.repository.TrainScheduleRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@Service
public class TrainDataPatchService {

    private final TrainScheduleRepository scheduleRepo;

    public TrainDataPatchService(TrainScheduleRepository scheduleRepo) {
        this.scheduleRepo = scheduleRepo;
    }

    @PostConstruct
    @Transactional
    public void patchLegacyTrains() {
        // Legacy Train Number -> New 2026 Number & Correct Name mapping
        Map<String, String[]> corrections = Map.of(
            "18645", new String[]{"18045", "East Coast Express (SHM-CHZ)"},
            "18646", new String[]{"18046", "East Coast Express (CHZ-SHM)"},
            "12277", new String[]{"12277", "Howrah - Puri Shatabdi Express"},
            "12278", new String[]{"12278", "Puri - Howrah Shatabdi Express"},
            "12821", new String[]{"12821", "Dhauli Express (SHM-PURI)"},
            "12822", new String[]{"12822", "Dhauli Express (PURI-SHM)"},
            "12841", new String[]{"12841", "Coromandel Express (SHM-MAS)"},
            "12842", new String[]{"12842", "Coromandel Express (MAS-SHM)"}
        );

        for (Map.Entry<String, String[]> entry : corrections.entrySet()) {
            String oldNo = entry.getKey();
            String newNo = entry.getValue()[0];
            String newName = entry.getValue()[1];

            List<TrainSchedule> rows = scheduleRepo.findByTrainNumberOrderByStopSequenceAsc(oldNo);
            if (!rows.isEmpty()) {
                for (TrainSchedule row : rows) {
                    row.setTrainNumber(newNo);
                    row.setTrainName(newName);
                }
                scheduleRepo.saveAll(rows);
            }
        }
        System.out.println("Applied 2026 Train Number & Name Corrections!");
    }
}