package com.evplanner.charging;

import com.evplanner.energy.BasicEnergyConsumptionModel;
import com.evplanner.journey.GeoPoint;
import com.evplanner.routing.RouteResult;
import com.evplanner.routing.RouteStationPositionCalculator;
import com.evplanner.station.ChargingConnector;
import com.evplanner.station.ChargingStation;
import com.evplanner.vehicle.Vehicle;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiStopChargingPlannerTest {

    private final MultiStopChargingPlanner planner =
            new MultiStopChargingPlanner(
                    new BasicEnergyConsumptionModel(),
                    new ChargingStationEligibilityService(),
                    new RouteStationPositionCalculator());

    @Test
    void shouldUseTwoStopsWhenNoSingleStationCanReachDestination() {
        Vehicle vehicle = vehicle();
        RouteResult route = route(500);

        ChargingStation first = station("S1", 100, 60);
        ChargingStation second = station("S2", 300, 60);
        first.setId(1L);
        second.setId(2L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle,
                BigDecimal.valueOf(60),
                BigDecimal.valueOf(15),
                route,
                List.of(first, second));

        assertNotNull(plan);
        assertEquals(2, plan.chargingRecommendations().size());
        assertEquals("S1", planStationExternalId(plan, first, second, 0));
        assertEquals("S2", planStationExternalId(plan, first, second, 1));
    }

    @Test
    void shouldPreferOneStopWhenItRequiresLessChargingTime() {
        Vehicle vehicle = vehicle();
        RouteResult route = route(300);

        ChargingStation early = station("EARLY", 90, 30);
        ChargingStation late = station("LATE", 200, 60);
        early.setId(3L);
        late.setId(4L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle,
                BigDecimal.valueOf(85),
                BigDecimal.valueOf(15),
                route,
                List.of(early, late));

        assertNotNull(plan);
        assertEquals(1, plan.chargingRecommendations().size());
        assertEquals(late.getId(), plan.chargingRecommendations().get(0).stationId());
    }

    /*
     * Vehicle: 60 kWh, 20 kWh/100 km → 3 km per SOC %.
     * Starting at 50 % with a 15 % reserve leaves 105 km of reach.
     * Station sits 90 km along a 300 km route.
     */

    @Test
    void shouldAcceptOnRouteStationWithinReach() {
        ChargingStation onRoute = station("ON", 90, 60, 0);
        onRoute.setId(10L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle(),
                BigDecimal.valueOf(50),
                BigDecimal.valueOf(15),
                route(300),
                List.of(onRoute));

        assertNotNull(plan);
    }

    @Test
    void shouldRejectStationWhoseDetourPutsItOutOfReach() {
        // 90 km along + 20 km off-route = 110 km > 105 km of reach.
        ChargingStation offRoute = station("OFF", 90, 60, 20);
        offRoute.setId(11L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle(),
                BigDecimal.valueOf(50),
                BigDecimal.valueOf(15),
                route(300),
                List.of(offRoute));

        assertNull(plan);
    }

    @Test
    void shouldIncludeDetourInChargeTargetAndTotalDetour() {
        // 5 km off-route: the return leg is 210 + 5 = 215 km = 71.67 % SOC.
        // Target = 71.67 + 15 reserve + 10 buffer ≈ 96.67 % (vs 95 % ignoring detour).
        ChargingStation offRoute = station("OFF", 90, 60, 5);
        offRoute.setId(12L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle(),
                BigDecimal.valueOf(50),
                BigDecimal.valueOf(15),
                route(300),
                List.of(offRoute));

        assertNotNull(plan);
        assertEquals(1, plan.chargingStops().size());

        double target = plan.chargingStops().get(0).targetSocPercent().doubleValue();
        assertEquals(96.67, target, 0.2);

        double detour = plan.totalDetourKm().doubleValue();
        assertEquals(10.0, detour, 0.2, "round-trip detour");

        // Destination arrival = target − 71.67 % ≈ reserve + buffer.
        assertEquals(25.0, plan.destinationArrivalSocPercent().doubleValue(), 0.2);
    }

    @Test
    void shouldUseOnlyCompatibleConnectorPowerForChargingTime() {
        ChargingStation station = station("MIXED", 200, 25, 0);
        station.addConnector(new ChargingConnector(
                station, "CHAdeMO", BigDecimal.valueOf(100), 2, 2));
        station.setId(13L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle(),
                BigDecimal.valueOf(85),
                BigDecimal.valueOf(15),
                route(300),
                List.of(station));

        assertNotNull(plan);
        assertEquals(0, BigDecimal.valueOf(25).compareTo(
                plan.chargingStops().get(0).chargingPowerKw()));
    }

    @Test
    void shouldSkipOutOfServiceStation() {
        ChargingStation broken = station("BROKEN", 200, 60, 0);
        broken.setStatus("OUT_OF_SERVICE");
        broken.setId(14L);

        MultiStopChargingPlan plan = planner.plan(
                vehicle(),
                BigDecimal.valueOf(85),
                BigDecimal.valueOf(15),
                route(300),
                List.of(broken));

        assertNull(plan);
    }

    private String planStationExternalId(
            MultiStopChargingPlan plan,
            ChargingStation first,
            ChargingStation second,
            int index) {

        Long id = plan.chargingRecommendations().get(index).stationId();

        if (id != null && id.equals(first.getId())) {
            return first.getExternalId();
        }

        if (id != null && id.equals(second.getId())) {
            return second.getExternalId();
        }

        return null;
    }

    private Vehicle vehicle() {
        return new Vehicle(
                "Test EV",
                BigDecimal.valueOf(60),
                BigDecimal.valueOf(60),
                BigDecimal.valueOf(400),
                BigDecimal.valueOf(20),
                "CCS2");
    }

    private RouteResult route(double distanceKm) {
        BigDecimal endpointLatitude =
                BigDecimal.valueOf(distanceKm / 111.0);

        BigDecimal midpointLatitude =
                BigDecimal.valueOf(distanceKm / 2.0 / 111.0);

        return new RouteResult(
                BigDecimal.valueOf(distanceKm),
                300,
                List.of(
                        new GeoPoint(BigDecimal.ZERO, BigDecimal.ZERO),
                        new GeoPoint(midpointLatitude, BigDecimal.ZERO),
                        new GeoPoint(endpointLatitude, BigDecimal.ZERO)));
    }

    private ChargingStation station(
            String externalId,
            double routeDistanceKm,
            double powerKw) {

        return station(externalId, routeDistanceKm, powerKw, 0);
    }

    /**
     * @param offRouteKm perpendicular distance east of the route (which runs
     *                   north along longitude 0)
     */
    private ChargingStation station(
            String externalId,
            double routeDistanceKm,
            double powerKw,
            double offRouteKm) {

        double latitude = routeDistanceKm / 111.0;
        double longitude = offRouteKm
                / (111.195 * Math.cos(Math.toRadians(latitude)));

        GeometryFactory geometryFactory = new GeometryFactory();

        ChargingStation station = new ChargingStation(
                externalId,
                externalId,
                BigDecimal.valueOf(latitude),
                BigDecimal.valueOf(longitude),
                geometryFactory.createPoint(
                        new Coordinate(longitude, latitude)));

        ChargingConnector connector = new ChargingConnector(
                station,
                "CCS2",
                BigDecimal.valueOf(powerKw),
                2,
                2);

        station.addConnector(connector);

        return station;
    }
}
