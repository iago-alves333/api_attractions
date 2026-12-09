package br.ufpb.iago.backend.integration;

import br.ufpb.iago.backend.repository.AttractionSlotRepository;
import br.ufpb.iago.backend.repository.PaymentRepository;
import br.ufpb.iago.backend.repository.ReservationEventRepository;
import br.ufpb.iago.backend.repository.ReservationRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration,classpath:db/dev",
        "spring.jpa.hibernate.ddl-auto=validate"
})
@Testcontainers(disabledWithoutDocker = true)
class DevSeedMigrationTest {

    static {
        if (System.getProperty("api.version") == null) {
            System.setProperty("api.version", "1.44");
        }
    }

    private static final DockerImageName POSTGIS_IMAGE = DockerImageName.parse("postgis/postgis:15-3.3")
            .asCompatibleSubstituteFor("postgres");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgis = new PostgreSQLContainer<>(POSTGIS_IMAGE)
            .withDatabaseName("titureco_seed_test")
            .withUsername("test")
            .withPassword("test");

    @Autowired private br.ufpb.iago.backend.repository.AttractionRepository attractionRepository;
    @Autowired private AttractionSlotRepository slotRepository;
    @Autowired private ReservationRepository reservationRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private ReservationEventRepository eventRepository;

    @Test
    @DisplayName("Migrations dev V2, V7 e V8 devem popular horários futuros para todas as atrações, reservas, pagamentos e eventos")
    void devSeedMigrationsLoadCleanly() {
        assertThat(slotRepository.count()).isGreaterThanOrEqualTo(50);
        assertThat(reservationRepository.count()).isGreaterThanOrEqualTo(9);
        assertThat(paymentRepository.count()).isGreaterThanOrEqualTo(8);
        assertThat(eventRepository.count()).isGreaterThanOrEqualTo(18);

        var now = java.time.LocalDateTime.now();
        var attractions = attractionRepository.findAll();
        assertThat(attractions).hasSizeGreaterThanOrEqualTo(8);
        for (var attraction : attractions) {
            var futureSlots = slotRepository.findByAttractionIdAndStartAtGreaterThanEqualOrderByStartAtAsc(
                    attraction.getId(), now
            );
            assertThat(futureSlots)
                    .as("Atração %s deve possuir horários futuros disponíveis", attraction.getTitle())
                    .isNotEmpty();
        }
    }
}
