package de.campusshop.dispatch.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.CarrierDto;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.Tariff;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ManifestKeys;
import de.campusshop.dispatch.repository.ShipmentRepository;
import jakarta.validation.Validator;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for {@link ShipmentRegistrationService} with <b>mocked</b> repository, archive and
 * tariff client. Cover the success path, the UNRATED path, the duplicate path and the clean-up when
 * the DynamoDB write fails.
 */
@ExtendWith(MockitoExtension.class)
class ShipmentRegistrationServiceTest {

    @Mock
    private ShipmentRepository shipments;
    @Mock
    private ManifestArchive archive;
    @Mock
    private TariffClient tariffClient;

    private ShipmentRegistrationService service;

    private List<ParcelDto> parcels = new ArrayList<>();

    private DispatchManifest manifest;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-20T09:15:00Z"), ZoneOffset.UTC);

    private final String rawManifest = ("""
            {
                "manifestNo": "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                "carrier": {
                    "carrierId": "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b",
                    "name": "Campus Couriers",
                    "contactEmail": "ops@campus-couriers.example"
                },
                "dispatchDate": "2026-11-20",
                "originWarehouse": "EDI-01",
                "parcels": [
                    { "tariffCode": "TRF-1", "weightKg": 2.5 },
                    { "tariffCode": "TRF-2", "weightKg": 0.8 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
            }""");

    @BeforeEach
    void setUp() {
        service = new ShipmentRegistrationService(shipments, archive, tariffClient, new ChargeCalculator(),
                new ManifestMapper(), clock);
        parcels.add(new ParcelDto("TRF-1", BigDecimal.valueOf(2.5)));
        parcels.add(new ParcelDto("TRF-2", BigDecimal.valueOf(0.8)));
        manifest = new DispatchManifest("4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                new CarrierDto("9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b", "Campus Couriers",
                        "ops@campus-couriers.example"), LocalDate.parse("2026-11-20"),
                "EDI-01", parcels);
    }


    @Test
    void registersArchivesAndIndexesAShipment() {
        when(tariffClient.findTariff("TRF-1")).thenReturn(
                Optional.of(new Tariff("TRF-1", "Standard",
                        BigDecimal.valueOf(4.50), BigDecimal.valueOf(1.20), BigDecimal.valueOf(0.10))));
        when(tariffClient.findTariff("TRF-2")).thenReturn(
                Optional.of(new Tariff("TRF-2", "Standard",
                        BigDecimal.valueOf(4.50), BigDecimal.valueOf(1.20), BigDecimal.valueOf(0.10))));
        ShipmentRecord record = service.register(manifest, rawManifest.getBytes(StandardCharsets.UTF_8));
        assertThat(record.totalCharge()).isEqualTo(BigDecimal.valueOf(14.26));
        verify(shipments).put(new ShipmentItem(record.shipmentRef(), record.manifestNo(), record.carrierId(), record.dispatchDate(), record.registeredAt(), record.state(), record.parcelCount(), record.totalCharge(), record.manifestKey()));
        verify(archive).archive(record.manifestKey(), rawManifest.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void unknownTariffLeavesTheParcelUnrated() {
        when(tariffClient.findTariff("TRF-1")).thenReturn(Optional.empty());
        when(tariffClient.findTariff("TRF-2")).thenReturn(Optional.of(new Tariff("TRF-2", "Standard", BigDecimal.valueOf(4.50), BigDecimal.valueOf(1.20), BigDecimal.valueOf(0.10))));
        ShipmentRecord record = service.register(manifest, rawManifest.getBytes(StandardCharsets.UTF_8));
        assertThat(record.parcels().getFirst().rating()).isEqualTo(Rating.UNRATED);
        assertThat(record.parcelCount()).isEqualTo(2);
        assertThat(record.totalCharge()).isLessThan(BigDecimal.valueOf(14.26));
        verify(shipments).put(new ShipmentItem(record.shipmentRef(), record.manifestNo(), record.carrierId(), record.dispatchDate(), record.registeredAt(), record.state(), record.parcelCount(), record.totalCharge(), record.manifestKey()));
        verify(archive).archive(record.manifestKey(), rawManifest.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void duplicateManifestIsRejectedBeforeAnythingIsWritten() {
        when(shipments.manifestExists("4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8")).thenReturn(true);
        assertThatThrownBy(() -> service.register(manifest, rawManifest.getBytes(StandardCharsets.UTF_8))).isInstanceOf(DuplicateManifestException.class);
        verify(shipments, never()).put(any());
        verify(archive, never()).archive(any(), any());
    }

    @Test
    void failedIndexWriteRemovesTheArchivedManifest() throws Exception {
        doThrow(new IllegalStateException()).when(shipments).put(any());
        //ShipmentRecord record = service.register(manifest, rawManifest.getBytes(StandardCharsets.UTF_8));
        assertThrows(RuntimeException.class, () -> service.register(manifest, rawManifest.getBytes(StandardCharsets.UTF_8)));
        verify(archive).remove(any());
    }
}
