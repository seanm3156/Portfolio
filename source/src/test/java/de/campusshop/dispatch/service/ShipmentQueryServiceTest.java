package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.*;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.exception.ShipmentNotFoundException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.Rating;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.Tariff;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ShipmentQueryServiceTest {

    @Mock
    private ShipmentRepository shipments;
    @Mock
    private ManifestArchive archive;

    private ShipmentQueryService service;

    @BeforeEach
    void setUp() {
        service = new ShipmentQueryService(shipments, archive, new ManifestMapper());
    }

    @Test
    void manifestFoundTest() {
        when(shipments.get(any())).thenReturn(Optional.of(new ShipmentItem(null, null, null, null, null, null, 0, null, "test")));
        when(archive.fetch(any())).thenReturn(Optional.of("test-bytes".getBytes(StandardCharsets.UTF_8)));
        assertThat(service.manifest("test")).isEqualTo("test-bytes".getBytes(StandardCharsets.UTF_8));
    }


    @Test
    void shipmentNotFoundTest() {
        when(shipments.get("test")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.find("test")).isInstanceOf(ShipmentNotFoundException.class);
    }

    @Test
    void manifestNotFoundTest() {
        when(shipments.get(any())).thenReturn(Optional.of(new ShipmentItem(null, null, null, null, null, null, 0, null, "test")));
        when(archive.fetch(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.manifest("test")).isInstanceOf(ShipmentNotFoundException.class);
    }

    @Test
    void deleteNotFoundTest() {
        assertThatThrownBy(() -> service.delete("test")).isInstanceOf(ShipmentNotFoundException.class);
    }
}
