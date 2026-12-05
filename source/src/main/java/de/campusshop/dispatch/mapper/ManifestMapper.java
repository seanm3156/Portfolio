package de.campusshop.dispatch.mapper;

import de.campusshop.dispatch.dto.ParcelCharge;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.dto.TariffResponse;
import de.campusshop.dispatch.model.*;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts between the external tariff JSON, the internal model and the response DTOs.
 *
 */
@Component
public class ManifestMapper {

    /** External tariff JSON to the internal {@link Tariff}. */
    public Tariff toTariff(TariffResponse response) {
        return new Tariff(response.tariffCode(), response.serviceName(), response.baseFee(),
                response.pricePerKg(), response.fuelSurchargeRate());
    }

    /** One priced parcel. For an UNRATED parcel all tariff fields and the charge are null. */
    public ParcelCharge toParcelCharge(RatedParcel parcel) {
        if (parcel.rating().equals(Rating.RATED)) {
            return new ParcelCharge(parcel.parcelNo(), parcel.tariffCode(), parcel.tariff().serviceName(),
                    parcel.weightKg(), parcel.tariff().baseFee(), parcel.tariff().pricePerKg(),
                    parcel.tariff().fuelSurchargeRate(), parcel.charge(), parcel.rating());
        } else {
            return new ParcelCharge(parcel.parcelNo(), null, null,
                    parcel.weightKg(), null, null,
                    null, null, parcel.rating());
        }
    }

    /** The full registration response: the stored item plus every priced parcel. */
    public ShipmentRecord toRecord(ShipmentItem item, List<RatedParcel> parcels) {
        return new ShipmentRecord(item.shipmentRef(), item.manifestNo(), item.carrierId(), item.dispatchDate(),
                item.registeredAt(), item.state(), item.parcelCount(), item.totalCharge(), item.manifestKey(),
                parcels.stream().map(this::toParcelCharge).toList());
    }

    /** The stored item as returned by the read endpoints (no parcels). */
    public ShipmentSummary toSummary(ShipmentItem item) {
        return new ShipmentSummary(item.shipmentRef(), item.manifestNo(), item.carrierId(), item.dispatchDate(),
                item.registeredAt(), item.state(), item.parcelCount(), item.totalCharge(), item.manifestKey());
    }

    public Map<String, AttributeValue> toItem(ShipmentItem i) {
        Map<String, AttributeValue> item = new HashMap<>();
        item.put("shipmentRef", AttributeValue.fromS(i.shipmentRef()));
        item.put("manifestNo", AttributeValue.fromS(i.manifestNo()));
        item.put("carrierId", AttributeValue.fromS(i.carrierId()));
        item.put("dispatchDate", AttributeValue.fromS(i.dispatchDate().toString()));
        item.put("registeredAt", AttributeValue.fromS(i.registeredAt().toString()));
        item.put("state", AttributeValue.fromS(i.state().toString()));
        item.put("parcelCount", AttributeValue.fromN(String.valueOf(i.parcelCount())));
        item.put("totalCharge", AttributeValue.fromN(i.totalCharge().toPlainString()));
        item.put("manifestKey", AttributeValue.fromS(i.manifestKey()));
        return item;
    }

    public ShipmentItem fromItem(Map<String, AttributeValue> item) {
        return new ShipmentItem(
                item.get("shipmentRef").s(),
                item.get("manifestNo").s(),
                item.get("carrierId").s(),
                LocalDate.parse(item.get("dispatchDate").s()),
                Instant.parse(item.get("registeredAt").s()),
                ShipmentState.valueOf(item.get("state").s()),
                Integer.parseInt(item.get("parcelCount").n()),
                new BigDecimal(item.get("totalCharge").n()),
                item.get("manifestKey").s());
    }
}
