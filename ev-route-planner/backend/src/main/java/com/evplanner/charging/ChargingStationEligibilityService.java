package com.evplanner.charging;

import com.evplanner.station.ChargingConnector;
import com.evplanner.station.ChargingStation;
import com.evplanner.vehicle.Vehicle;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

@Service
public class ChargingStationEligibilityService {

    /**
     * Station statuses that mean the station cannot be relied on for a stop.
     *
     * A denylist (rather than an allowlist) is used deliberately: status is
     * free text from data sources, and transient states such as "OCCUPIED"
     * still describe a working station. A missing status is treated as
     * unknown and therefore usable.
     */
    private static final Set<String> NON_OPERATIONAL_STATUSES = Set.of(
            "OUT_OF_SERVICE",
            "OFFLINE",
            "UNAVAILABLE",
            "INOPERATIVE",
            "FAULTED",
            "MAINTENANCE",
            "UNDER_MAINTENANCE",
            "CLOSED",
            "DECOMMISSIONED",
            "PLANNED",
            "UNDER_CONSTRUCTION");

    public boolean isEligible(
            Vehicle vehicle,
            ChargingStation station) {

        return isOperational(station)
                && maxCompatiblePowerKw(vehicle, station).signum() > 0;
    }

    public boolean isOperational(ChargingStation station) {

        String status = station.getStatus();

        if (status == null || status.isBlank()) {
            return true;
        }

        String normalized = status.trim()
                .toUpperCase(Locale.ROOT)
                .replace(' ', '_')
                .replace('-', '_');

        return !NON_OPERATIONAL_STATUSES.contains(normalized);
    }

    /**
     * Highest power among the station's connectors that this vehicle can
     * actually use, or zero when none are usable.
     */
    public BigDecimal maxCompatiblePowerKw(
            Vehicle vehicle,
            ChargingStation station) {

        if (vehicle.getDefaultConnectorType() == null ||
                station.getConnectors() == null) {
            return BigDecimal.ZERO;
        }

        return station.getConnectors()
                .stream()
                .filter(connector -> isCompatible(vehicle, connector))
                .map(ChargingConnector::getPowerKw)
                .max(BigDecimal::compareTo)
                .orElse(BigDecimal.ZERO);
    }

    private boolean isCompatible(
            Vehicle vehicle,
            ChargingConnector connector) {

        if (connector.getConnectorType() == null ||
                !connector.getConnectorType()
                        .equalsIgnoreCase(
                                vehicle.getDefaultConnectorType())) {
            return false;
        }

        if (connector.getPowerKw() == null ||
                connector.getPowerKw().signum() <= 0) {
            return false;
        }

        Integer availableCount = connector.getAvailableCount();

        return availableCount == null || availableCount > 0;
    }
}
