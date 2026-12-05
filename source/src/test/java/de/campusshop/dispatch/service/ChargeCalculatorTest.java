package de.campusshop.dispatch.service;

import de.campusshop.dispatch.model.Tariff;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Random;

public class ChargeCalculatorTest {
    ChargeCalculator calc = new ChargeCalculator();

    @Test
    void randomTest() {
        Random rand = new Random();
        for (int i=0; i<1000; i++) {
            BigDecimal baseFee = BigDecimal.valueOf(rand.nextFloat()*100).abs();
            BigDecimal pricePerKg = BigDecimal.valueOf(rand.nextFloat()*100).abs();
            BigDecimal surcharge = BigDecimal.valueOf(rand.nextFloat()*100).abs();
            BigDecimal weight = BigDecimal.valueOf(rand.nextFloat()*100).abs();
            BigDecimal result = calc.charge(new Tariff("test", "test", baseFee, pricePerKg, surcharge), weight);
            assertThat(result).isGreaterThan(BigDecimal.ZERO).isEqualTo((baseFee.add(pricePerKg.multiply(weight))).multiply(
                    BigDecimal.ONE.add(surcharge)).setScale(2, RoundingMode.HALF_UP));
        }
    }

    @Test
    void roundingTest() {
        // 0.5 x 1.03 = 0.515 -> should round to 0.512
        BigDecimal charge = calc.charge(new Tariff("test", "test", BigDecimal.valueOf(0.5), BigDecimal.ZERO, BigDecimal.valueOf(0.03)), BigDecimal.ZERO);
        assertThat(charge).isEqualTo(BigDecimal.valueOf(0.52).setScale(2, RoundingMode.HALF_UP));
    }
}
