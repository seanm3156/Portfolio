package de.campusshop.dispatch.service;

import de.campusshop.dispatch.client.TariffClient;
import de.campusshop.dispatch.dto.DispatchManifest;
import de.campusshop.dispatch.dto.ParcelDto;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.exception.DuplicateManifestException;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.*;
import de.campusshop.dispatch.repository.ManifestArchive;
import de.campusshop.dispatch.repository.ManifestKeys;
import de.campusshop.dispatch.repository.ShipmentRepository;
import org.apache.logging.log4j.util.InternalException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.InternalServerErrorException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Registers a validated manifest. Dependencies are wired for you through constructor injection.
 *
 * <p>implement {@link #register} in the order of CW2 spec §4.0 — duplicate check,
 * archive in S3, price every parcel, index in DynamoDB, and remove the archived object again if the
 * DynamoDB write fails.
 */
@Service
public class ShipmentRegistrationService {

    private static final Logger log = LoggerFactory.getLogger(ShipmentRegistrationService.class);

    private final ShipmentRepository shipments;
    private final ManifestArchive archive;
    private final TariffClient tariffClient;
    private final ChargeCalculator calculator;
    private final ManifestMapper mapper;
    private final Clock clock;

    public ShipmentRegistrationService(ShipmentRepository shipments, ManifestArchive archive, TariffClient tariffClient,
                                       ChargeCalculator calculator, ManifestMapper mapper, Clock clock) {
        this.shipments = shipments;
        this.archive = archive;
        this.tariffClient = tariffClient;
        this.calculator = calculator;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * @param manifest    the parsed and validated manifest
     * @param rawManifest the request body exactly as received; this is what goes to S3
     */
    public ShipmentRecord register(DispatchManifest manifest, byte[] rawManifest) {
        // Reject duplicates
        if (shipments.manifestExists(manifest.manifestNo())) {
            throw new DuplicateManifestException(manifest.manifestNo());
        } else {
            log.info("Manifest is not duplicate");
            // generate shipmentRef
            String shipmentRef = UUID.randomUUID().toString();
            // archive raw manifest
            String manifestKey = ManifestKeys.keyFor(manifest.carrier().carrierId(), shipmentRef);
            archive.archive(manifestKey, rawManifest);
            // charge parcels
            BigDecimal totalCharge = BigDecimal.ZERO;
            int count = 0;
            List<RatedParcel> ratedParcels = new ArrayList<>();
            for (ParcelDto parcel : manifest.parcels()) {
                Optional<Tariff> tariff = tariffClient.findTariff(parcel.tariffCode());
                BigDecimal charge = null;
                count += 1;
                Tariff tariffs = null;
                if (tariff.isPresent()) {
                    log.info("Tariff found");
                    charge = calculator.charge(tariff.get(), parcel.weightKg());
                    totalCharge = totalCharge.add(charge);
                    tariffs = tariff.get();
                }
                ratedParcels.add(new RatedParcel(count, parcel.tariffCode(),
                        parcel.weightKg(), tariffs, charge));
            }
            // write shipment
            ShipmentItem item = new ShipmentItem(shipmentRef, manifest.manifestNo(), manifest.carrier().carrierId(),
                    manifest.dispatchDate(), clock.instant(), ShipmentState.REGISTERED, count, totalCharge, manifestKey);
            try {
                shipments.put(item);
            } catch (Exception e) {
                archive.remove(manifestKey);
                throw new RuntimeException(e);
            }
            return mapper.toRecord(item, ratedParcels);
        }
    }

}
