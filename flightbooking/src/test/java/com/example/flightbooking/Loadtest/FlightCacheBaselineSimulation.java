package com.example.flightbooking.Loadtest;

import static io.gatling.javaapi.core.CoreDsl.*;
import static io.gatling.javaapi.http.HttpDsl.*;

import io.gatling.javaapi.core.ScenarioBuilder;
import io.gatling.javaapi.core.Simulation;
import io.gatling.javaapi.http.HttpProtocolBuilder;

import java.time.LocalDate;

/**
 * Baseline load test for the public read APIs that will later use Cache-Aside.
 * Keep this exact workload unchanged when comparing the cached implementation.
 *
 * Required JVM property:
 *   -DsearchDate=yyyy-MM-dd
 *
 * Optional JVM property:
 *   -DbaseUrl=http://localhost:3000
 */
public class FlightCacheBaselineSimulation extends Simulation {

    public FlightCacheBaselineSimulation() {
        String baseUrl = System.getProperty("baseUrl", "http://localhost:3000");
        String rawSearchDate = System.getProperty("searchDate");

        if (rawSearchDate == null || rawSearchDate.isBlank()) {
            throw new IllegalArgumentException(
                    "Missing -DsearchDate=yyyy-MM-dd. Choose a date that has future HAN-SGN flights in MySQL."
            );
        }

        LocalDate searchDate = LocalDate.parse(rawSearchDate.trim());
        String searchDateText = searchDate.toString();

        // calendar-prices checks a 7-day window starting at centerDate - 2 days.
        // Set centerDate = searchDate + 2 so that the same test week includes searchDate.
        String calendarCenterDate = searchDate.plusDays(2).toString();

        HttpProtocolBuilder httpProtocol = http
                .baseUrl(baseUrl)
                .acceptHeader("application/json")
                .userAgentHeader("SkyBooking-Gatling-Baseline");

        ScenarioBuilder readApis = scenario("Baseline - Flight Read APIs")
                .exec(
                        http("Flight Search")
                                .get("/flights/search")
                                .queryParam("sourceAirportCode", "HAN")
                                .queryParam("destAirportCode", "SGN")
                                .queryParam("departureDate", searchDateText)
                                .queryParam("passengers", "1")
                                .queryParam("cabinClass", "ECONOMY")
                                .queryParam("sortBy", "price")
                                .check(status().is(200))
                )
                .pause(1)
                .exec(
                        http("Calendar Prices")
                                .get("/flights/calendar-prices")
                                .queryParam("sourceAirportCode", "HAN")
                                .queryParam("destAirportCode", "SGN")
                                .queryParam("date", calendarCenterDate)
                                .queryParam("passengers", "1")
                                .queryParam("cabinClass", "ECONOMY")
                                .check(status().is(200))
                );

        setUp(
                readApis.injectOpen(
                        rampUsersPerSec(1).to(5).during(30),
                        constantUsersPerSec(5).during(180)
                )
        ).protocols(httpProtocol);
    }
}
