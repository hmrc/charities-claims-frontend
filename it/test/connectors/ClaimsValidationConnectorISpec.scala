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

import com.github.tomakehurst.wiremock.client.WireMock.{aResponse, getRequestedFor, stubFor, urlEqualTo, verify}
import com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED
import models.*
import org.scalatest.time.{Seconds, Span}
import org.scalatest.concurrent.PatienceConfiguration.Timeout
import org.scalatest.wordspec.AnyWordSpec
import play.api.http.Status.{INTERNAL_SERVER_ERROR, NOT_FOUND, OK}
import play.api.libs.json.{JsObject, Json}
import uk.gov.hmrc.http.HeaderCarrier
import util.TestResources
import utils.{ComponentSpecHelper, TestDataUtils, WiremockMethods}

class ClaimsValidationConnectorISpec extends ComponentSpecHelper with WiremockMethods with TestDataUtils {

  private val connector = app.injector.instanceOf[ClaimsValidationConnector]

  given HeaderCarrier = HeaderCarrier()

  private val reference = FileUploadReference("file-ref")

  private val retryTimeSeconds       = 10
  private val nonStandardErrorStatus = 499
  private val finalErrorStatus       = 469

  "createUploadTracking" should {

    "return true when backend returns success" in {
      val request =
        CreateUploadTrackingRequest(
          reference = UpscanReference(reference),
          validationType = ValidationType.GiftAid,
          uploadUrl = "https://upload",
          initiateTimestamp = "2025-01-01T00:00:00Z",
          fields = Map("key" -> "value")
        )

      val response = SuccessResponse(success = true)

      when(POST, s"/charities-claims-validation/$claimId/create-upload-tracking", request)
        .thenReturn(OK, response)

      val result = connector.createUploadTracking(claimId, request).futureValue

      result shouldBe true
    }

    "return false when backend returns success false" in {
      val request = CreateUploadTrackingRequest(
        reference = UpscanReference(reference),
        validationType = ValidationType.GiftAid,
        uploadUrl = "https://upload",
        initiateTimestamp = "2025-01-01T00:00:00Z",
        fields = Map("key" -> "value")
      )

      val response = SuccessResponse(success = false)

      when(POST, s"/charities-claims-validation/$claimId/create-upload-tracking", request)
        .thenReturn(OK, response)

      val result = connector.createUploadTracking(claimId, request).futureValue
      result shouldBe false
    }
  }

  "getUploadSummary" should {

    "return uploads when backend returns 200" in {
      val response =
        GetUploadSummaryResponse(
          uploads = Seq(
            UploadSummary(
              reference = reference,
              validationType = ValidationType.GiftAid,
              fileStatus = FileStatus.VALIDATED
            )
          )
        )

      when(GET, s"/charities-claims-validation/$claimId/upload-results")
        .thenReturn(OK, response)

      val result = connector.getUploadSummary(claimId).futureValue

      result shouldBe response
    }

    "return empty upload summary when backend returns CLAIM_DOES_NOT_EXIST" in {
      when(GET, s"/charities-claims-validation/$claimId/upload-results")
        .thenReturn(NOT_FOUND, "CLAIM_DOES_NOT_EXIST")
      val result = connector.getUploadSummary(claimId).futureValue
      result shouldBe GetUploadSummaryResponse(uploads = Nil)
    }

    "throw an exception when backend returns unexpected JSON" in {
      val url = s"/charities-claims-validation/$claimId/upload-results"
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("""{"invalid": "json"}""")
          )
      )
      connector
        .getUploadSummary(claimId)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns incorrect JSON structure" in {
      val url = s"/charities-claims-validation/$claimId/upload-results"
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("""{"uploads": "not-an-array"}""")
          )
      )
      connector
        .getUploadSummary(claimId)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns 404 with empty body" in {
      when(GET, s"/charities-claims-validation/$claimId/upload-results")
        .thenReturn(NOT_FOUND, "")

      connector
        .getUploadSummary(claimId)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns 500" in {
      when(GET, s"/charities-claims-validation/$claimId/upload-results")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector
        .getUploadSummary(claimId)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
    "throw an exception after all retry attempts fail" in {
      val url = s"/charities-claims-validation/$claimId/upload-results"
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary retry exhaustion")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Second attempt")
      )
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary retry exhaustion")
          .whenScenarioStateIs("Second attempt")
          .willReturn(aResponse().withStatus(nonStandardErrorStatus))
          .willSetStateTo("Third attempt")
      )
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary retry exhaustion")
          .whenScenarioStateIs("Third attempt")
          .willReturn(aResponse().withStatus(finalErrorStatus))
      )
      connector
        .getUploadSummary(claimId)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "return upload summary after succeeding on second attempt" in {
      val url      = s"/charities-claims-validation/$claimId/upload-results"
      val response = GetUploadSummaryResponse(
        uploads = Seq(
          UploadSummary(
            reference = reference,
            validationType = ValidationType.GiftAid,
            fileStatus = FileStatus.VALIDATED
          )
        )
      )
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary second attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Success")
      )
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary second attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )
      val result   = connector
        .getUploadSummary(claimId)
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        )
      result shouldBe response
      verify(2, getRequestedFor(urlEqualTo(url)))
    }

    "return upload summary after succeeding on third attempt" in {

      val url = s"/charities-claims-validation/$claimId/upload-results"

      val response = GetUploadSummaryResponse(
        uploads = Seq(
          UploadSummary(
            reference = reference,
            validationType = ValidationType.GiftAid,
            fileStatus = FileStatus.VALIDATED
          )
        )
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary third attempt")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(nonStandardErrorStatus))
          .willSetStateTo("Second attempt")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary third attempt")
          .whenScenarioStateIs("Second attempt")
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Success")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Upload summary third attempt")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector
        .getUploadSummary(claimId)
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        )

      result shouldBe response

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

  }

  "getUploadResult" should {

    "return upload result when backend returns 200" in {

      val response =
        Json
          .parse(
            s"""
        {
          "reference": "$reference",
          "validationType": "GiftAid",
          "fileStatus": "VERIFYING"
        }
        """
          )
          .as[GetUploadResultResponse]

      when(GET, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(OK, response)

      val result = connector.getUploadResult(claimId, reference).futureValue

      result.reference shouldBe reference
    }

    "return awaiting upload result when backend returns 200" in {

      val response = GetUploadResultAwaitingUpload(
        reference = reference,
        validationType = ValidationType.GiftAid,
        uploadUrl = "https://upload"
      )

      val responseJson =
        Json.toJson(response).as[JsObject] ++
          Json.obj("fileStatus" -> "AWAITING_UPLOAD")

      when(GET, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(OK, responseJson)

      val result = connector.getUploadResult(claimId, reference).futureValue

      result shouldBe response
    }

    "return validated Gift Aid result when backend returns 200" in {

      val responseJson = Json.parse(
        TestResources.readTestResource(
          "/test-get-upload-result-validated-gift-aid.json"
        )
      )

      val expected = responseJson.as[GetUploadResultResponse]

      when(GET, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(OK, responseJson)

      val result = connector.getUploadResult(claimId, reference).futureValue

      result shouldBe expected
      result shouldBe a[GetUploadResultValidatedGiftAid]
    }
  }

  "deleteSchedule" should {

    "return response when deletion succeeds" in {

      val response = DeleteScheduleResponse(success = true)

      when(DELETE, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(OK, response)

      val result = connector.deleteSchedule(claimId, reference).futureValue

      result shouldBe response
    }

    "throw an exception when deletion returns success false" in {
      val response = DeleteScheduleResponse(success = false)
      when(DELETE, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(OK, response)
      connector
        .deleteSchedule(claimId, reference)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when deletion returns malformed JSON" in {
      val url = s"/charities-claims-validation/$claimId/upload-results/$reference"
      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .delete(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody("""{"invalid"}""")
          )
      )
      connector
        .deleteSchedule(claimId, reference)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when deletion returns 404" in {
      when(DELETE, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(NOT_FOUND, "")

      connector
        .deleteSchedule(claimId, reference)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when deletion returns 500" in {
      when(DELETE, s"/charities-claims-validation/$claimId/upload-results/$reference")
        .thenReturn(INTERNAL_SERVER_ERROR, "")
      connector
        .deleteSchedule(claimId, reference)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
  }

  "updateUploadStatus" should {

    "return true when update succeeds" in {

      val request  = UpdateUploadStatusRequest(FileStatus.VERIFYING)
      val response = SuccessResponse(success = true)

      when(PUT, s"/charities-claims-validation/$claimId/upload-results/$reference", request)
        .thenReturn(OK, response)

      val result = connector.updateUploadStatus(claimId, reference, FileStatus.VERIFYING).futureValue

      result shouldBe true
    }
  }
}
