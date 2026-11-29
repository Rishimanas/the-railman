package com.railradar.service;

import com.railradar.model.TrainSchedule;
import com.railradar.repository.TrainScheduleRepository;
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

    @Transactional
    public void patchLegacyTrains() {
        Map<String, String[]> corrections = Map.ofEntries(
            Map.entry("18645", new String[]{"18045", "East Coast Express (SHM-CHZ)"}),
            Map.entry("18646", new String[]{"18046", "East Coast Express (CHZ-SHM)"}),
            Map.entry("12277", new String[]{"12277", "Howrah - Puri Shatabdi Express"}),
            Map.entry("12278", new String[]{"12278", "Puri - Howrah Shatabdi Express"}),
            Map.entry("12821", new String[]{"12821", "Dhauli Express (SHM-PURI)"}),
            Map.entry("12822", new String[]{"12822", "Dhauli Express (PURI-SHM)"}),
            Map.entry("12841", new String[]{"12841", "Coromandel Express (SHM-MAS)"}),
            Map.entry("12842", new String[]{"12842", "Coromandel Express (MAS-SHM)"}),
            Map.entry("17015", new String[]{"17015", "Visakha Express (BBS-SC)"}),
            Map.entry("17016", new String[]{"17016", "Visakha Express (SC-BBS)"}),
            Map.entry("12839", new String[]{"12839", "Howrah - MGR Chennai Central Mail"}),
            Map.entry("12840", new String[]{"12840", "MGR Chennai Central - Howrah Mail"})
        );

        int updatedTrains = 0;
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
                updatedTrains++;
            }
        }
        System.out.println("Applied 2026 Train Number & Name Corrections to " + updatedTrains + " trains!");
    }
}