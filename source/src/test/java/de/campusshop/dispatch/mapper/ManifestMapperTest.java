package de.campusshop.dispatch.mapper;

import de.campusshop.dispatch.dto.ParcelCharge;
import de.campusshop.dispatch.dto.ShipmentRecord;
import de.campusshop.dispatch.dto.ShipmentSummary;
import de.campusshop.dispatch.dto.TariffResponse;
import de.campusshop.dispatch.model.*;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ManifestMapperTest {

    ManifestMapper mapper = new ManifestMapper();

    @Test
    void toTariffTest() {
        String tariffCode = "code";
        String serviceName = "name";
        BigDecimal baseFee = BigDecimal.ONE;
        BigDecimal pricePerKg = BigDecimal.ONE;
        BigDecimal surcharge = BigDecimal.TEN;
        Tariff tariff = mapper.toTariff(new TariffResponse(tariffCode, serviceName, baseFee, pricePerKg, surcharge, 2));
        assertThat(tariff).isInstanceOf(Tariff.class);
        assertThat(tariff.code()).isEqualTo(tariffCode);
        assertThat(tariff.serviceName()).isEqualTo(serviceName);
        assertThat(tariff.baseFee()).isEqualTo(baseFee);
        assertThat(tariff.pricePerKg()).isEqualTo(pricePerKg);
        assertThat(tariff.fuelSurchargeRate()).isEqualTo(surcharge);
    }

    @Test
    void toParcelChargeRatedTest() {
        Tariff tariff = new Tariff("code", "name", BigDecimal.ONE, BigDecimal.ONE, BigDecimal.ONE);
        ParcelCharge parcelCharge = mapper.toParcelCharge(new RatedParcel(1, "code",
                BigDecimal.ONE, tariff, BigDecimal.TEN));
        assertThat(parcelCharge).isInstanceOf(ParcelCharge.class);
        assertThat(parcelCharge.rating()).isEqualTo(Rating.RATED);
    }

    @Test
    void toParcelChargeUnratedTest() {
        ParcelCharge parcelCharge = mapper.toParcelCharge(new RatedParcel(1, "code",
                BigDecimal.ONE, null, null));
        assertThat(parcelCharge).isInstanceOf(ParcelCharge.class);
        assertThat(parcelCharge.rating()).isEqualTo(Rating.UNRATED);
    }

    @Test
    void toRecordTest() {
        List<RatedParcel> parcels = new ArrayList<>();
        parcels.add(new RatedParcel(1, "code", BigDecimal.ONE, null, null));
        ShipmentRecord record = mapper.toRecord(new ShipmentItem("ref", "no", "id",
                LocalDate.now(), Instant.now(), ShipmentState.REGISTERED, 1, BigDecimal.ZERO, "1"), parcels);
        assertThat(record).isInstanceOf(ShipmentRecord.class);
        assertThat(record.parcels()).isEqualTo(parcels.stream().map(mapper::toParcelCharge).toList());
    }

    @Test
    void toSummaryTest() {
        ShipmentSummary summary = mapper.toSummary(new ShipmentItem("ref", "no", "id", LocalDate.now(),
                Instant.now(), ShipmentState.REGISTERED, 1, BigDecimal.ZERO, "k"));
        assertThat(summary).isInstanceOf(ShipmentSummary.class);
    }

    @Test
    void toAndFromItemTest() {
        ShipmentItem shipmentItem = new ShipmentItem("ref", "no", "id", LocalDate.parse("2024-02-02"),
                Instant.ofEpochSecond(2), ShipmentState.REGISTERED, 1, BigDecimal.ZERO, "k");
        Map<String, AttributeValue> item = mapper.toItem(shipmentItem);
        assertThat(item.get("shipmentRef")).isInstanceOf(AttributeValue.class);
        assertThat(mapper.fromItem(item)).isEqualTo(shipmentItem);
    }
}
