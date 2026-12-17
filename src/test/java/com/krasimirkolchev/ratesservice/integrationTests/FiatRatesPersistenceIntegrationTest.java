package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.persistence.FiatRatesModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createFiatRatesModel;
import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;

class FiatRatesPersistenceIntegrationTest extends BaseIntegrationTest {

    @Test
    void findActive_shouldReturnActiveRate_whenFound() {
        FiatRatesModel usdEur = createFiatRatesModel(
                "mcc",
                "USD",
                "EUR",
                "1.17000000",
                CurrencyState.ACTIVE);

        fiatRatesRepository.saveAndFlush(usdEur);

        Optional<CurrencyRate> result = fiatRatesPersistence.findActive("mcc", "USD", "EUR");

        assertThat(result).isPresent();
        CurrencyRate rate = result.get();

        assertThat(rate.getBase()).isEqualTo(usdEur.getBase());
        assertThat(rate.getQuote()).isEqualTo(usdEur.getQuote());
        assertThat(rate.getRate()).isEqualTo(usdEur.getPrice());
    }

    @Test
    void findActive_shouldReturnOptionalEmpty_whenNotFound() {
        FiatRatesModel usdEur = createFiatRatesModel(
                "mcc",
                "USD",
                "EUR",
                "1.17",
                CurrencyState.INACTIVE);

        fiatRatesRepository.saveAndFlush(usdEur);
        Optional<CurrencyRate> result = fiatRatesPersistence.findActive("mcc", "USD", "GBP");

        assertThat(result).isEmpty();
    }

    @Test
    void replaceAll_shouldDeactivateOldRatesAndSaveAllNewRates() {
        FiatRatesModel usdEurOld = createFiatRatesModel(
                "mcc",
                "USD",
                "EUR",
                "1.17000000",
                CurrencyState.ACTIVE);

        FiatRatesModel usdGbpOld = createFiatRatesModel(
                "mcc",
                "USD",
                "GBP",
                "0.80000000",
                CurrencyState.ACTIVE);

        fiatRatesRepository.saveAllAndFlush(List.of(usdEurOld, usdGbpOld));

        CurrencyRate usdEurNew = createRate("mcc", "USD", "EUR", "1.19000000");
        CurrencyRate usdGbpNew = createRate("mcc", "USD", "GBP", "0.70000000");

        fiatRatesPersistence.replaceAll("mcc", List.of(usdEurNew, usdGbpNew));

        List<FiatRatesModel> rates = fiatRatesRepository.findAll();

        assertThat(rates).hasSize(4);
        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdEurOld.getBase())
                                && rate.getQuote().equals(usdEurOld.getQuote())
                                && (rate.getPrice().compareTo(usdEurOld.getPrice())) == 0)
                .singleElement()
                .extracting(FiatRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.INACTIVE);

        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdGbpOld.getBase())
                                && rate.getQuote().equals(usdGbpOld.getQuote())
                                && (rate.getPrice().compareTo(usdGbpOld.getPrice())) == 0)
                .singleElement()
                .extracting(FiatRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.INACTIVE);

        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdEurNew.getBase())
                                && rate.getQuote().equals(usdEurNew.getQuote())
                                && (rate.getPrice().compareTo(usdEurNew.getRate())) == 0)
                .singleElement()
                .extracting(FiatRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.ACTIVE);

        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdGbpNew.getBase())
                                && rate.getQuote().equals(usdGbpNew.getQuote())
                                && (rate.getPrice().compareTo(usdGbpNew.getRate())) == 0)
                .singleElement()
                .extracting(FiatRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.ACTIVE);
    }
}