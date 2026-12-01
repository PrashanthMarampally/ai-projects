package com.evplanner.charging;

import com.evplanner.journey.ChargingStopPlan;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of multi-stop charging optimization for one route.
 *
 * @param totalDetourKm                extra kilometres driven to reach stations
 *                                     off the route and return (round trip)
 * @param destinationArrivalSocPercent SOC on arrival at the destination,
 *                                     including the drive back from the last
 *                                     station's detour
 */
public record MultiStopChargingPlan(
        List<ChargingStopPlan> chargingStops,
        BigDecimal totalChargingMinutes,
        BigDecimal totalDetourKm,
        BigDecimal destinationArrivalSocPercent
) {
    /** Convenience constructor for callers that don't track arrival SOC. */
    public MultiStopChargingPlan(
            List<ChargingStopPlan> chargingStops,
            BigDecimal totalChargingMinutes,
            BigDecimal totalDetourKm) {
        this(chargingStops, totalChargingMinutes, totalDetourKm, null);
    }

    /** Backward-compatible accessor for existing internal callers/tests. */
    @JsonIgnore
    public List<ChargingStopPlan> chargingRecommendations() {
        return chargingStops;
    }
}
