package com.krasimirkolchev.ratesservice;

import com.krasimirkolchev.apicommon.config.CryptoAssetConfig;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableDiscoveryClient
@Import(CryptoAssetConfig.class)
public class RatesServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(RatesServiceApplication.class, args);
    }

}
