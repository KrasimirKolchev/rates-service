package com.krasimirkolchev.ratesservice.suite;

import org.junit.platform.suite.api.IncludeTags;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;
import org.junit.platform.suite.api.SuiteDisplayName;

/**
 * Every test that extends BaseIntegrationTest (the tag is inherited): MySQL + Redis + WireMock, needs Docker.
 * Run it from the IDE; Maven (Failsafe) selects the same tests with groups=integration.
 */
@Suite
@SuiteDisplayName("Rates Service - Integration Tests")
@SelectPackages("com.krasimirkolchev.ratesservice")
@IncludeTags("integration")
public class IntegrationTestSuite {
}