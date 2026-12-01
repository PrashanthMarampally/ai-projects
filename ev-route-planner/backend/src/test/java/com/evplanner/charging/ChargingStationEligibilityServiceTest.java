package com.evplanner.charging;

import com.evplanner.station.ChargingConnector;
import com.evplanner.station.ChargingStation;
import com.evplanner.vehicle.Vehicle;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ChargingStationEligibilityServiceTest {

    private final ChargingStationEligibilityService service =
            new ChargingStationEligibilityService();

    private final Vehicle ccs2Vehicle = new Vehicle(
            "Test EV",
            BigDecimal.valueOf(60),
            BigDecimal.valueOf(60),
            BigDecimal.valueOf(400),
            BigDecimal.valueOf(20),
            "CCS2");

    @Test
    void powerComesOnlyFromConnectorsTheVehicleCanUse() {
        ChargingStation station = station(null);
        addConnector(station, "CHAdeMO", 100, 2);
        addConnector(station, "CCS2", 25, 2);

        assertEquals(0, BigDecimal.valueOf(25)
                .compareTo(service.maxCompatiblePowerKw(ccs2Vehicle, station)));
    }

    @Test
    void connectorTypeMatchIsCaseInsensitive() {
        ChargingStation station = station(null);
        addConnector(station, "ccs2", 60, 1);

        assertEquals(0, BigDecimal.valueOf(60)
                .compareTo(service.maxCompatiblePowerKw(ccs2Vehicle, station)));
    }

    @Test
    void fullyOccupiedConnectorsAreIgnored() {
        ChargingStation station = station(null);
        addConnector(station, "CCS2", 120, 0);
        addConnector(station, "CCS2", 30, 1);

        assertEquals(0, BigDecimal.valueOf(30)
                .compareTo(service.maxCompatiblePowerKw(ccs2Vehicle, station)));
    }

    @Test
    void stationWithOnlyIncompatibleConnectorsIsNotEligible() {
        ChargingStation station = station(null);
        addConnector(station, "CHAdeMO", 100, 2);

        assertFalse(service.isEligible(ccs2Vehicle, station));
    }

    @Test
    void nonOperationalStationsAreNotEligible() {
        for (String status : new String[] {
                "OUT_OF_SERVICE", "out of service", "Offline", "decommissioned", "under-maintenance"}) {
            ChargingStation station = station(status);
            addConnector(station, "CCS2", 60, 2);

            assertFalse(service.isEligible(ccs2Vehicle, station),
                    "status '" + status + "' should not be eligible");
        }
    }

    @Test
    void availableOrUnknownStatusIsEligible() {
        for (String status : new String[] {"AVAILABLE", "OCCUPIED", null, ""}) {
            ChargingStation station = station(status);
            addConnector(station, "CCS2", 60, 2);

            assertTrue(service.isEligible(ccs2Vehicle, station),
                    "status '" + status + "' should be eligible");
        }
    }

    private ChargingStation station(String status) {
        ChargingStation station = new ChargingStation(
                "S", "S",
                BigDecimal.ZERO, BigDecimal.ZERO,
                new GeometryFactory().createPoint(new Coordinate(0, 0)));
        station.setStatus(status);
        return station;
    }

    private void addConnector(
            ChargingStation station, String type, double powerKw, int available) {
        station.addConnector(new ChargingConnector(
                station, type, BigDecimal.valueOf(powerKw), 2, available));
    }
}
