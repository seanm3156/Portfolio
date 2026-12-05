package de.campusshop.dispatch.service;

import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.exception.ManifestValidationException;
import de.campusshop.dispatch.exception.ShipmentNotFoundException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read and delete operations on registered shipments. Unknown shipments end in
 * {@code ShipmentNotFoundException} (404).
 *
 */
@Service
public class ShipmentQueryService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentQueryService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final ManifestMapper mapper;

    public ShipmentQueryService(ShipmentRepository shipments, ManifestArchive archive, ManifestMapper mapper) {
        this.shipments = shipments;
        this.archive = archive;
        this.mapper = mapper;
    }

    public ShipmentSummary find(String shipmentRef) {
        Optional<ShipmentItem> item = shipments.get(shipmentRef);
        if (item.isPresent()) {
            log.info("Service found shipment");
            return mapper.toSummary(item.get());
        } else {
            throw new ShipmentNotFoundException(shipmentRef);
        }
    }

    /** Oldest dispatchDate first. */
    public List<ShipmentSummary> listByCarrier(String carrierId) {
        log.info("service listed by carrier");
        List<ShipmentItem> items = shipments.listByCarrier(carrierId);
        return items.stream().map(mapper::toSummary).toList();
    }

    /** The archived manifest bytes. */
    public byte[] manifest(String shipmentRef) {
        String manifest = find(shipmentRef).manifestKey();
        Optional<byte[]> bytes = archive.fetch(manifest);
        if (bytes.isPresent()) {
            log.info("Service found manifest");
            return bytes.get();
        } else {
            throw new ShipmentNotFoundException(shipmentRef);
        }
    }

    public void delete(String shipmentRef) {
        try {
            String manifest = find(shipmentRef).manifestKey();
            shipments.remove(shipmentRef);
            // delete the archive
            archive.remove(manifest);
            log.info("Service deleted shipment and manifest");
        } catch (Exception e) {
            throw new ShipmentNotFoundException(shipmentRef);
        }
    }


}
