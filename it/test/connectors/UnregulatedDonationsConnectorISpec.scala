/*
 * Copyright 2026 HM Revenue & Customs
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package connectors

import com.github.tomakehurst.wiremock.client.WireMock
import com.github.tomakehurst.wiremock.client.WireMock.{aResponse, stubFor, urlEqualTo}
import org.scalatest.concurrent.PatienceConfiguration.Timeout
import org.scalatest.time.{Seconds, Span}
import com.github.tomakehurst.wiremock.client.WireMock.{getRequestedFor, verify}
import com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED
import play.api.libs.json.Json
import models.GetTotalUnregulatedDonationsResponse
import org.scalatest.wordspec.AnyWordSpec
import play.api.http.Status.{INTERNAL_SERVER_ERROR, NOT_FOUND, OK}
import uk.gov.hmrc.http.HeaderCarrier
import utils.{ComponentSpecHelper, TestDataUtils, WiremockMethods}

class UnregulatedDonationsConnectorISpec extends ComponentSpecHelper with WiremockMethods with TestDataUtils {

  private val connector: UnregulatedDonationsConnector = app.injector.instanceOf[UnregulatedDonationsConnector]

  given HeaderCarrier = HeaderCarrier()

  private val charityReference = "1234567890"

  "getTotalUnregulatedDonations" should {

    "return total when backend returns 200" in {

      val response =
        GetTotalUnregulatedDonationsResponse(
          unregulatedDonationsTotal = BigDecimal(250.75)
        )

      when(GET, s"/charities-claims/charities/$charityReference/unregulated-donations")
        .thenReturn(OK, response)

      val result = connector.getTotalUnregulatedDonations(charityReference).futureValue

      result shouldBe Some(BigDecimal(250.75))
    }

    "throw an exception when backend returns malformed JSON" in {
      val url = s"/charities-claims/charities/$charityReference/unregulated-donations"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("{unregulatedDonationsTotal: 123.45}")
          )
      )

      connector
        .getTotalUnregulatedDonations(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns incorrect JSON structure" in {
      val url = s"/charities-claims/charities/$charityReference/unregulated-donations"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("""{"claimsCount":1,"claimsList":[{"claimId":123}]}""")
          )
      )

      connector
        .getTotalUnregulatedDonations(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns 500" in {
      when(GET, s"/charities-claims/charities/$charityReference/unregulated-donations")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector
        .getTotalUnregulatedDonations(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception after all retry attempts fail" in {
      val url = s"/charities-claims/charities/$charityReference/unregulated-donations"

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated retry exhaustion")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(500))
          .willSetStateTo("Second")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated retry exhaustion")
          .whenScenarioStateIs("Second")
          .willReturn(aResponse().withStatus(499))
          .willSetStateTo("Third")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated retry exhaustion")
          .whenScenarioStateIs("Third")
          .willReturn(aResponse().withStatus(469))
      )

      connector
        .getTotalUnregulatedDonations(charityReference)
        .failed
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        ) shouldBe a[Exception]

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "return total after succeeding on second attempt" in {
      val url      = s"/charities-claims/charities/$charityReference/unregulated-donations"
      val response = GetTotalUnregulatedDonationsResponse(BigDecimal(250.75))

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated second attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(500))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated second attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector
        .getTotalUnregulatedDonations(charityReference)
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        )

      result shouldBe Some(BigDecimal(250.75))
      verify(2, getRequestedFor(urlEqualTo(url)))
    }

    "return total after succeeding on third attempt" in {
      val url      = s"/charities-claims/charities/$charityReference/unregulated-donations"
      val response = GetTotalUnregulatedDonationsResponse(BigDecimal(250.75))

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated third attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(499))
          .willSetStateTo("Second")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated third attempt")
          .whenScenarioStateIs("Second")
          .willReturn(aResponse().withStatus(500))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .get(urlEqualTo(url))
          .inScenario("Unregulated third attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector
        .getTotalUnregulatedDonations(charityReference)
        .futureValue(
          timeout = Timeout(Span(10, Seconds))
        )

      result shouldBe Some(BigDecimal(250.75))
      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "return None when backend returns 404" in {

      when(GET, s"/charities-claims/charities/$charityReference/unregulated-donations")
        .thenReturn(NOT_FOUND)

      val result = connector.getTotalUnregulatedDonations(charityReference).futureValue

      result shouldBe None
    }
  }
}
