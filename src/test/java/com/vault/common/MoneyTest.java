package com.vault.common;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "0          | ₹0.00",
            "5          | ₹0.05",
            "15025      | ₹150.25",
            "100000     | ₹1,000.00",
            "10000000   | ₹1,00,000.00",
            "1234567890 | ₹1,23,45,678.90",
            "-250       | -₹2.50"})
    void usesIndianDigitGrouping(long paise, String expected) {
        assertThat(Money.format(paise)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"10000000 | Rs 1,00,000.00"})
    void asciiVersionForThePdf(long paise, String expected) {
        assertThat(Money.formatAscii(paise)).isEqualTo(expected);
    }
}
