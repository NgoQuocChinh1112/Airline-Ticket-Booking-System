package com.example.flightbooking.service;

import com.example.flightbooking.entity.*;
import com.example.flightbooking.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Component
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);

    private final AirportRepository airportRepository;
    private final AircraftRepository aircraftRepository;
    private final FlightRepository flightRepository;
    private final FlightSeatRepository flightSeatRepository;
    private final PricingRepository pricingRepository;
    private final AncillaryItemRepository ancillaryItemRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public DataSeeder(AirportRepository airportRepository,
                      AircraftRepository aircraftRepository,
                      FlightRepository flightRepository,
                      FlightSeatRepository flightSeatRepository,
                      PricingRepository pricingRepository,
                      AncillaryItemRepository ancillaryItemRepository,
                      UserRepository userRepository,
                      PasswordEncoder passwordEncoder) {
        this.airportRepository = airportRepository;
        this.aircraftRepository = aircraftRepository;
        this.flightRepository = flightRepository;
        this.flightSeatRepository = flightSeatRepository;
        this.pricingRepository = pricingRepository;
        this.ancillaryItemRepository = ancillaryItemRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(String... args) {
        seedUsers();
        seedAncillaries();

        if (flightRepository.count() > 0) {
            log.info("Dữ liệu chuyến bay đã tồn tại, bỏ qua seed.");
            return;
        }

        log.info("Đang tạo dữ liệu sân bay, máy bay và chuyến bay mẫu...");

        Airport han = airportRepository.save(new Airport("HAN", "Nội Bài", "Hà Nội"));
        Airport sgn = airportRepository.save(new Airport("SGN", "Tân Sơn Nhất", "TP.HCM"));
        Airport dad = airportRepository.save(new Airport("DAD", "Đà Nẵng", "Đà Nẵng"));
        Airport hph = airportRepository.save(new Airport("HPH", "Cát Bi", "Hải Phòng"));
        Airport cxr = airportRepository.save(new Airport("CXR", "Cam Ranh", "Nha Trang"));
        Airport pqc = airportRepository.save(new Airport("PQC", "Phú Quốc", "Kiên Giang"));

        Aircraft a321 = aircraftRepository.save(new Aircraft("Airbus A321", 60));
        Aircraft a320 = aircraftRepository.save(new Aircraft("Airbus A320", 60));

        Instant now = Instant.now();
        int[] dayOffsets = {0, 1, 2, 3, 5};

        for (int offset : dayOffsets) {
            Instant departureDay = now.plus(offset, ChronoUnit.DAYS);

            createFlightWithSeats("VN101-" + offset, "Vietnam Airlines", a321, han, sgn, departureDay.plus(8, ChronoUnit.HOURS), 2);
            createFlightWithSeats("VJ102-" + offset, "VietJet Air", a320, sgn, han, departureDay.plus(10, ChronoUnit.HOURS), 2);
            createFlightWithSeats("QH205-" + offset, "Bamboo Airways", a321, han, dad, departureDay.plus(14, ChronoUnit.HOURS), 1);
            createFlightWithSeats("VN310-" + offset, "Vietnam Airlines", a320, sgn, cxr, departureDay.plus(16, ChronoUnit.HOURS), 1);
            createFlightWithSeats("VJ450-" + offset, "VietJet Air", a321, hph, sgn, departureDay.plus(18, ChronoUnit.HOURS), 2);
            createFlightWithSeats("VN620-" + offset, "Vietnam Airlines", a321, sgn, pqc, departureDay.plus(12, ChronoUnit.HOURS), 1);
        }

        log.info("Hoàn tất seed dữ liệu mẫu cho nhiều ngày.");
    }

    private void seedUsers() {
        if (!userRepository.existsByEmail("admin@skybooking.vn")) {
            User admin = new User();
            admin.setEmail("admin@skybooking.vn");
            admin.setPasswordHash(passwordEncoder.encode("admin123"));
            admin.setFullName("Quản Trị Viên SkyBooking");
            admin.setRole(Role.ADMIN);
            userRepository.save(admin);
        }

        if (!userRepository.existsByEmail("test@example.com")) {
            User customer = new User();
            customer.setEmail("test@example.com");
            customer.setPasswordHash(passwordEncoder.encode("123456"));
            customer.setFullName("Nguyễn Văn An");
            customer.setRole(Role.USER);
            userRepository.save(customer);
        }
    }

    private void seedAncillaries() {
        if (ancillaryItemRepository.count() == 0) {
            ancillaryItemRepository.saveAll(List.of(
                    new AncillaryItem("BAG_20KG", "Hành lý ký gửi 20kg", "Thêm 01 kiện hành lý ký gửi tối đa 20kg", new BigDecimal("250000")),
                    new AncillaryItem("BAG_30KG", "Hành lý ký gửi 30kg", "Thêm 01 kiện hành lý ký gửi tối đa 30kg", new BigDecimal("380000")),
                    new AncillaryItem("MEAL_HOT", "Suất ăn nóng & Đồ uống", "Bữa ăn tiêu chuẩn phục vụ trên chuyến bay", new BigDecimal("120000")),
                    new AncillaryItem("INSURANCE", "Bảo hiểm trễ/hủy chuyến", "Bồi thường lên tới 2.000.000đ khi chuyến bay thay đổi", new BigDecimal("95000"))
            ));
        }
    }

    private void createFlightWithSeats(String flightNumber, String airlineName, Aircraft aircraft,
                                       Airport source, Airport dest, Instant departureTime,
                                       long durationHours) {
        Flight flight = new Flight();
        flight.setFlightNumber(flightNumber);
        flight.setAirlineName(airlineName);
        flight.setAircraft(aircraft);
        flight.setSourceAirport(source);
        flight.setDestAirport(dest);
        flight.setDepartureTime(departureTime);
        flight.setArrivalTime(departureTime.plus(durationHours, ChronoUnit.HOURS));
        flight.setTotalSeats(60);
        flight.setAvailableSeats(60);

        flight = flightRepository.save(flight);

        FlightPricingRule lastMinuteRule = new FlightPricingRule();
        lastMinuteRule.setFlight(flight);
        lastMinuteRule.setDaysBeforeDeparture(1);
        lastMinuteRule.setPriceMultiplier(new BigDecimal("1.15"));
        pricingRepository.save(lastMinuteRule);

        FlightPricingRule highDemandRule = new FlightPricingRule();
        highDemandRule.setFlight(flight);
        highDemandRule.setOccupancyPercentage(0.70);
        highDemandRule.setPriceMultiplier(new BigDecimal("1.25"));
        pricingRepository.save(highDemandRule);

        List<FlightSeat> seats = new ArrayList<>();
        String[] cols = {"A", "B", "C", "D", "E", "F"};

        for (int row = 1; row <= 10; row++) {
            for (String col : cols) {
                FlightSeat seat = new FlightSeat();
                seat.setFlight(flight);
                seat.setSeatNumber(row + col);
                seat.setStatus(SeatStatus.AVAILABLE);

                if (row <= 2) {
                    seat.setSeatClass("BUSINESS");
                    seat.setPrice(new BigDecimal("3000000"));
                    seat.setHandBaggage("02 kiện (10kg/kiện)");
                    seat.setCheckedBaggage("01 kiện 32kg");
                    seat.setAllowDateChange(true);
                    seat.setAllowRefund(true);
                    seat.setFareNote("Miễn phí đổi ngày bay; Được hoàn hủy vé");
                } else {
                    seat.setSeatClass("ECONOMY");
                    seat.setPrice(new BigDecimal("1200000"));
                    seat.setHandBaggage("01 kiện 07kg");
                    seat.setCheckedBaggage("0kg (Mua thêm nếu có nhu cầu)");
                    seat.setAllowDateChange(true);
                    seat.setAllowRefund(false);
                    seat.setFareNote("Thu phí đổi ngày bay 350.000đ + chênh lệch giá vé; Không hoàn vé");
                }
                seats.add(seat);
            }
        }
        flightSeatRepository.saveAll(seats);
    }
}