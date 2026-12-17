package com.krasimirkolchev.ratesservice.integrationTests;

import com.krasimirkolchev.ratesservice.dto.CurrencyRate;
import com.krasimirkolchev.ratesservice.enums.CurrencyState;
import com.krasimirkolchev.ratesservice.persistence.CryptoRatesModel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createCryptoRatesModel;
import static com.krasimirkolchev.ratesservice.RatesTestsCommon.createRate;
import static org.assertj.core.api.Assertions.assertThat;

class CryptoRatesPersistenceIntegrationTest extends BaseIntegrationTest {

    @Test
    void findActive_shouldReturnActiveRate_whenFound() {
        CurrencyRate usdBtc = createRate("cmc", "USD", "BTC", "0.00001600");

        cryptoRatesPersistence.replaceAll("cmc", List.of(usdBtc));

        Optional<CurrencyRate> result = cryptoRatesPersistence.findActive("cmc", "USD", "BTC");

        assertThat(result).isPresent();
        CurrencyRate rate = result.get();

        assertThat(rate.getBase()).isEqualTo(usdBtc.getBase());
        assertThat(rate.getQuote()).isEqualTo(usdBtc.getQuote());
        assertThat(rate.getRate()).isEqualByComparingTo(usdBtc.getRate());
    }

    @Test
    void findActive_shouldReturnOptionalEmpty_whenNotFound() {
        CryptoRatesModel usdBtc = createCryptoRatesModel(
                "cmc",
                "USD",
                "BTC",
                "0.000016",
                CurrencyState.INACTIVE);

        cryptoRatesRepository.saveAndFlush(usdBtc);
        Optional<CurrencyRate> result = cryptoRatesPersistence.findActive("cmc", "USD", "LTC");

        assertThat(result.isEmpty());
    }

    @Test
    void replaceAll_shouldDeactivateOldRatesAndSaveAllNewRates() {
        CryptoRatesModel usdBtcOld = createCryptoRatesModel(
                "cmc",
                "USD",
                "BTC",
                "0.00001600",
                CurrencyState.ACTIVE);

        CryptoRatesModel usdLtcOld = createCryptoRatesModel(
                "cmc",
                "USD",
                "LTC",
                "0.00000800",
                CurrencyState.ACTIVE);

        cryptoRatesRepository.saveAllAndFlush(List.of(usdBtcOld, usdLtcOld));

        CurrencyRate usdBtcNew = createRate("cmc", "USD", "BTC","0.00001700");
        CurrencyRate usdLtcNew = createRate("cmc", "USD", "LTC","0.00000700");

        cryptoRatesPersistence.replaceAll("cmc", List.of(usdBtcNew, usdLtcNew));

        List<CryptoRatesModel> rates = cryptoRatesRepository.findAll();

        assertThat(rates).hasSize(4);
        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdBtcOld.getBase())
                                && rate.getQuote().equals(usdBtcOld.getQuote())
                                && (rate.getPrice().compareTo(usdBtcOld.getPrice())) == 0)
                .singleElement()
                .extracting(CryptoRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.INACTIVE);

        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdLtcOld.getBase())
                                && rate.getQuote().equals(usdLtcOld.getQuote())
                                && (rate.getPrice().compareTo(usdLtcOld.getPrice())) == 0)
                .singleElement()
                .extracting(CryptoRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.INACTIVE);

        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdBtcNew.getBase())
                                && rate.getQuote().equals(usdBtcNew.getQuote())
                                && (rate.getPrice().compareTo(usdBtcNew.getRate())) == 0)
                .singleElement()
                .extracting(CryptoRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.ACTIVE);

        assertThat(rates).filteredOn(rate ->
                        rate.getBase().equals(usdLtcNew.getBase())
                                && rate.getQuote().equals(usdLtcNew.getQuote())
                                && (rate.getPrice().compareTo(usdLtcNew.getRate())) == 0)
                .singleElement()
                .extracting(CryptoRatesModel::getCurrencyState)
                .isEqualTo(CurrencyState.ACTIVE);
    }
}