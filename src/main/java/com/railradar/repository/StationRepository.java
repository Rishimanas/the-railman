package com.railradar.repository;

import com.railradar.model.Station;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StationRepository extends JpaRepository<Station, String> {
    List<Station> findByLatitudeBetweenAndLongitudeBetween(
        double minLat, double maxLat, double minLng, double maxLng
    );
}
