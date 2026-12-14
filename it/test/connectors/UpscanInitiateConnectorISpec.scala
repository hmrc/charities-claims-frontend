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
import com.github.tomakehurst.wiremock.client.WireMock.{postRequestedFor, verify}
import com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED
import play.api.libs.json.Json
import models.*
import org.scalatest.wordspec.AnyWordSpec
import play.api.http.Status.{BAD_REQUEST, INTERNAL_SERVER_ERROR, OK}
import uk.gov.hmrc.http.HeaderCarrier
import utils.{ComponentSpecHelper, TestDataUtils, WiremockMethods}

class UpscanInitiateConnectorISpec extends ComponentSpecHelper with WiremockMethods with TestDataUtils {

  private val connector = app.injector.instanceOf[UpscanInitiateConnector]

  given HeaderCarrier = HeaderCarrier()

  private val retryTimeSeconds   = 10
  private val secondAttemptCount = 2
  private val thirdAttemptCount  = 3

  private val minimumFileSize = 1
  private val maximumFileSize = 1000

  "initiate" should {

    "throw an exception when backend returns 400" in {
      val request = UpscanInitiateRequest(
        successRedirect = "http://localhost/success",
        errorRedirect = "http://localhost/error",
        minimumFileSize = Some(minimumFileSize),
        maximumFileSize = Some(maximumFileSize)
      )

      when(POST, "/upscan/v2/initiate")
        .thenReturn(BAD_REQUEST)

      connector
        .initiate(claimId, request)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns malformed JSON" in {
      val request = UpscanInitiateRequest(
        successRedirect = "http://localhost/success",
        errorRedirect = "http://localhost/error",
        minimumFileSize = Some(minimumFileSize),
        maximumFileSize = Some(maximumFileSize)
      )

      stubFor(
        WireMock
          .post(urlEqualTo("/upscan/v2/initiate"))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("{invalidJson}")
          )
      )

      connector
        .initiate(claimId, request)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception after all retry attempts fail" in {
      val request = UpscanInitiateRequest(
        successRedirect = "http://localhost/success",
        errorRedirect = "http://localhost/error",
        minimumFileSize = Some(minimumFileSize),
        maximumFileSize = Some(maximumFileSize)
      )

      val url = "/upscan/v2/initiate"

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan retry exhaustion")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Second")
      )

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan retry exhaustion")
          .whenScenarioStateIs("Second")
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Third")
      )

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan retry exhaustion")
          .whenScenarioStateIs("Third")
          .willReturn(aResponse().withStatus(BAD_REQUEST))
      )

      connector
        .initiate(claimId, request)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]

      verify(thirdAttemptCount, postRequestedFor(urlEqualTo(url)))
    }

    "return response after succeeding on second attempt" in {
      val request = UpscanInitiateRequest(
        successRedirect = "http://localhost/success",
        errorRedirect = "http://localhost/error",
        minimumFileSize = Some(minimumFileSize),
        maximumFileSize = Some(maximumFileSize)
      )

      val response = UpscanInitiateResponse(
        reference = UpscanReference("test-reference"),
        uploadRequest = UploadRequest(
          href = "https://upload-url",
          fields = Map("key" -> "value")
        )
      )

      val url = "/upscan/v2/initiate"

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan second attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan second attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector
        .initiate(claimId, request)
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        )

      result shouldBe response
      verify(secondAttemptCount, postRequestedFor(urlEqualTo(url)))
    }

    "return response after succeeding on third attempt" in {
      val request = UpscanInitiateRequest(
        successRedirect = "http://localhost/success",
        errorRedirect = "http://localhost/error",
        minimumFileSize = Some(minimumFileSize),
        maximumFileSize = Some(maximumFileSize)
      )

      val response = UpscanInitiateResponse(
        reference = UpscanReference("test-reference"),
        uploadRequest = UploadRequest(
          href = "https://upload-url",
          fields = Map("key" -> "value")
        )
      )

      val url = "/upscan/v2/initiate"

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan third attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Second")
      )

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan third attempt")
          .whenScenarioStateIs("Second")
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Success")
      )

      stubFor(
        WireMock
          .post(urlEqualTo(url))
          .inScenario("Upscan third attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector
        .initiate(claimId, request)
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        )

      result shouldBe response
      verify(thirdAttemptCount, postRequestedFor(urlEqualTo(url)))
    }

    "return UpscanInitiateResponse when backend returns 200" in {
      val request =
        UpscanInitiateRequest(
          successRedirect = "http://localhost/success",
          errorRedirect = "http://localhost/error",
          minimumFileSize = Some(minimumFileSize),
          maximumFileSize = Some(maximumFileSize)
        )

      val response =
        UpscanInitiateResponse(
          reference = UpscanReference("test-reference"),
          uploadRequest = UploadRequest(
            href = "https://upload-url",
            fields = Map("key" -> "value")
          )
        )

      when(POST, "/upscan/v2/initiate")
        .thenReturn(OK, response)

      val result = connector.initiate(claimId, request).futureValue

      result shouldBe response
    }
  }
}
