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
import models.*
import org.scalatest.concurrent.PatienceConfiguration.Timeout
import org.scalatest.time.{Seconds, Span}
import org.scalatest.wordspec.AnyWordSpec
import play.api.http.Status.{BAD_REQUEST, INTERNAL_SERVER_ERROR, NOT_FOUND, NO_CONTENT, OK}
import uk.gov.hmrc.http.HeaderCarrier
import utils.{ComponentSpecHelper, TestDataUtils, WiremockMethods}
import play.api.libs.json.Json
import com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED

class ClaimsConnectorISpec extends ComponentSpecHelper with WiremockMethods with TestDataUtils {

  private val connector              = app.injector.instanceOf[ClaimsConnector]
  given HeaderCarrier                = HeaderCarrier()
  private val retryTimeSeconds       = 10
  private val nonStandardErrorStatus = 499
  private val finalErrorStatus       = 469

  "retrieveUnsubmittedClaims" should {

    "return claims when backend returns 200" in {

      val response =
        GetClaimsResponse(
          claimsCount = 1,
          claimsList = List(
            ClaimInfo(claimId, Some("1234567890"), Some("Test charity"))
          )
        )

      when(GET, "/charities-claims/claims\\?claimSubmitted=false")
        .thenReturn(OK, response)

      val result = connector.retrieveUnsubmittedClaims.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      )

      result shouldBe response
    }

    "throw an exception when backend returns malformed JSON" in {

      val url = "/charities-claims/claims?claimSubmitted=false"

      val malformedJson: String = """{"claimsCount": 1, "claimsList": [{"claimId": 123}]"""

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(malformedJson)
          )
      )

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      ) shouldBe a[Exception]
    }

    "throw an exception when backend returns incorrect JSON structure" in {

      val url = "/charities-claims/claims?claimSubmitted=false"

      val invalidJson: String = """{"claimsCount": 1, "claimsList": [{"claimId": 123}]"""

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(invalidJson)
          )
      )

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      ) shouldBe a[Exception]
    }

    "return claims after retrying a failed request" in {

      val url = "/charities-claims/claims?claimSubmitted=false"

      val response = GetClaimsResponse(
        claimsCount = 1,
        claimsList = List(
          ClaimInfo(claimId, Some("1234567890"), Some("Test charity"))
        )
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry unsubmitted claims")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Success")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry unsubmitted claims")
          .whenScenarioStateIs("Success")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector.retrieveUnsubmittedClaims.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      )

      result shouldBe response

      verify(2, getRequestedFor(urlEqualTo(url)))

    }

    "return claims after retrying twice" in {

      val url = "/charities-claims/claims?claimSubmitted=false"

      val response = GetClaimsResponse(
        claimsCount = 1,
        claimsList = List(
          ClaimInfo(claimId, Some("1234567890"), Some("Test charity"))
        )
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry unsubmitted claims twice")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(nonStandardErrorStatus))
          .willSetStateTo("Second attempt")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry unsubmitted claims twice")
          .whenScenarioStateIs("Second attempt")
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Third attempt")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry unsubmitted claims twice")
          .whenScenarioStateIs("Third attempt")
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(Json.stringify(Json.toJson(response)))
          )
      )

      val result = connector.retrieveUnsubmittedClaims.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      )

      result shouldBe response

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "throw an exception after all retry attempts fail" in {

      val url = "/charities-claims/claims?claimSubmitted=false"

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry exhaustion")
          .whenScenarioStateIs(STARTED)
          .willReturn(aResponse().withStatus(INTERNAL_SERVER_ERROR))
          .willSetStateTo("Second attempt")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry exhaustion")
          .whenScenarioStateIs("Second attempt")
          .willReturn(aResponse().withStatus(nonStandardErrorStatus))
          .willSetStateTo("Third attempt")
      )

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .get(urlEqualTo(url))
          .inScenario("Retry exhaustion")
          .whenScenarioStateIs("Third attempt")
          .willReturn(aResponse().withStatus(finalErrorStatus))
      )

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      ) shouldBe a[Exception]

      verify(3, getRequestedFor(urlEqualTo(url)))
    }

    "throw an exception when backend returns 404" in {

      when(GET, "/charities-claims/claims\\?claimSubmitted=false")
        .thenReturn(NOT_FOUND)

      connector.retrieveUnsubmittedClaims.failed.futureValue(
        timeout = Timeout(Span(retryTimeSeconds, Seconds))
      ) shouldBe a[Exception]
    }
  }

  "saveClaim" should {

    "send POST request and return response" in {

      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false,
        claimReferenceNumber = Some("1234567890")
      )

      val expectedRequest = SaveClaimRequest(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false,
        claimReferenceNumber = Some("1234567890")
      )

      val response =
        SaveClaimResponse(
          claimId = claimId,
          lastUpdatedReference = "test-ref"
        )

      when(POST, "/charities-claims/claims", expectedRequest)
        .thenReturn(OK, response)

      val result = connector.saveClaim(repaymentDetails).futureValue

      result.claimId              shouldBe claimId
      result.lastUpdatedReference shouldBe "test-ref"
    }
  }

  "getClaim" should {

    "return claim when backend returns 200" in {
      when(GET, "/charities-claims/claims/claim-1")
        .thenReturn(OK, claim)

      val result = connector.getClaim("claim-1").futureValue

      result shouldBe Some(claim)
    }

    "return None when backend returns 404" in {

      when(GET, "/charities-claims/claims/claim-404")
        .thenReturn(NOT_FOUND)

      val result = connector.getClaim("claim-404").futureValue

      result shouldBe None
    }

    "throw an exception when backend returns 500" in {
      when(GET, "/charities-claims/claims/claim-500")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector
        .getClaim("claim-500")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
  }

  "updateLastVisitedAt" should {
    "return unit when backend returns 200" in {
      when(PATCH, "/charities-claims/claims/claim-1/last-visited-at")
        .thenReturn(OK, Json.obj())

      val result: Unit = connector.updateLastVisitedAt("claim-1").futureValue

      result shouldBe ()
    }
  }

  "updateClaim" should {

    "send PUT request and return response" in {
      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false,
        claimReferenceNumber = Some("1234567890")
      )
      val request          =
        UpdateClaimRequest(
          lastUpdatedReference = "1234567890",
          repaymentClaimDetails = repaymentDetails
        )

      val response =
        UpdateClaimResponse(success = true, lastUpdatedReference = "1234567890")

      when(PUT, "/charities-claims/claims/claim-1", request)
        .thenReturn(OK, response)

      val result = connector.updateClaim("claim-1", request).futureValue

      result shouldBe response
    }

    "throw updatedByAnotherUserException when backend returns 400" in {

      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false
      )

      val request = UpdateClaimRequest(
        lastUpdatedReference = "1234567890",
        repaymentClaimDetails = repaymentDetails
      )

      when(PUT, "/charities-claims/claims/claim-1", request)
        .thenReturn(
          BAD_REQUEST,
          Json.obj("errorCode" -> "UPDATED_BY_ANOTHER_USER")
        )

      connector.updateClaim("claim-1", request).failed.futureValue shouldBe
        a[UpdatedByAnotherUserException]
    }

    "throw UnsubmittedClaimsLimitExceededException when backend returns 400" in {

      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false
      )

      val request = UpdateClaimRequest(
        lastUpdatedReference = "1234567890",
        repaymentClaimDetails = repaymentDetails
      )

      when(PUT, "/charities-claims/claims/claim-1", request)
        .thenReturn(
          BAD_REQUEST,
          Json.obj("errorCode" -> "UNSUBMITTED_CLAIMS_LIMIT_EXCEEDED")
        )

      connector.updateClaim("claim-1", request).failed.futureValue shouldBe
        a[UnsubmittedClaimsLimitExceededException]
    }

    "throw UnsubmittedClaimExistsForCharityException when backend returns 400" in {

      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false
      )

      val request = UpdateClaimRequest(
        lastUpdatedReference = "1234567890",
        repaymentClaimDetails = repaymentDetails
      )

      when(PUT, "/charities-claims/claims/claim-1", request)
        .thenReturn(
          BAD_REQUEST,
          Json.obj("errorCode" -> "UNSUBMITTED_CLAIM_EXISTS_FOR_CHARITY")
        )

      connector.updateClaim("claim-1", request).failed.futureValue shouldBe
        a[UnsubmittedClaimExistsForCharityException]
    }

    "throw UnknownClaimError when backend returns an unknown error code" in {

      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false
      )

      val request = UpdateClaimRequest(
        lastUpdatedReference = "1234567890",
        repaymentClaimDetails = repaymentDetails
      )

      when(PUT, "/charities-claims/claims/claim-1", request)
        .thenReturn(
          BAD_REQUEST,
          Json.obj("errorCode" -> "SOME_UNKNOWN_ERROR")
        )

      connector.updateClaim("claim-1", request).failed.futureValue shouldBe
        a[UnknownClaimError]
    }

    "throw an exception when backend returns malformed 400 error response" in {

      val repaymentDetails = RepaymentClaimDetails(
        claimingGiftAid = true,
        claimingTaxDeducted = true,
        claimingUnderGiftAidSmallDonationsScheme = false
      )

      val request = UpdateClaimRequest(
        lastUpdatedReference = "1234567890",
        repaymentClaimDetails = repaymentDetails
      )

      val malformedErrorJson: String = """{"errorCode": """

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .put(urlEqualTo("/charities-claims/claims/claim-1"))
          .withRequestBody(
            com.github.tomakehurst.wiremock.client.WireMock.equalToJson(
              Json.stringify(Json.toJson(request))
            )
          )
          .willReturn(
            aResponse()
              .withStatus(BAD_REQUEST)
              .withBody(malformedErrorJson)
          )
      )

      connector
        .updateClaim("claim-1", request)
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
  }

  "deleteClaim" should {

    "return true when backend returns success" in {

      val response =
        DeleteClaimResponse(success = true)

      when(DELETE, "/charities-claims/claims/claim-1")
        .thenReturn(OK, response)

      val result = connector.deleteClaim("claim-1").futureValue

      result shouldBe true
    }

    "return false when backend returns success false" in {

      val response = DeleteClaimResponse(success = false)

      when(DELETE, "/charities-claims/claims/claim-1")
        .thenReturn(OK, response)

      val result = connector.deleteClaim("claim-1").futureValue

      result shouldBe false
    }

    "throw an exception when backend returns malformed JSON" in {

      val url = "/charities-claims/claims/claim-1"

      val malformedJson: String = """{"claimsCount": 1, "claimsList": [{"claimId": 123}]"""

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .delete(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(malformedJson)
          )
      )

      connector
        .deleteClaim("claim-1")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns incorrect JSON structure" in {

      val url = "/charities-claims/claims/claim-1"

      val invalidJson: String = """{"claimsCount": 1, "claimsList": [{"claimId": 123}]"""

      stubFor(
        com.github.tomakehurst.wiremock.client.WireMock
          .delete(urlEqualTo(url))
          .willReturn(
            aResponse()
              .withStatus(OK)
              .withBody(invalidJson)
          )
      )

      connector
        .deleteClaim("claim-1")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns 404" in {

      when(DELETE, "/charities-claims/claims/claim-404")
        .thenReturn(NOT_FOUND)

      connector
        .deleteClaim("claim-404")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }

    "throw an exception when backend returns 500" in {

      when(DELETE, "/charities-claims/claims/claim-500")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector
        .deleteClaim("claim-500")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
  }

  "submitClaim" should {

    "return true when backend returns success" in {

      val request =
        SubmitClaimRequest(
          claimId = "claim-1",
          lastUpdatedReference = "1234567890",
          declarationLanguage = "en"
        )

      val response =
        SubmitClaimResponse(success = true, submissionReference = "test-ref")

      when(POST, "/charities-claims/chris", request)
        .thenReturn(OK, response)

      val result = connector.submitClaim("claim-1", "1234567890", "en").futureValue

      result shouldBe response
    }

    "throw UpdatedByAnotherUserException when backend returns 400" in {

      val request = SubmitClaimRequest(
        claimId = "claim-1",
        lastUpdatedReference = "1234567890",
        declarationLanguage = "cy"
      )

      when(POST, "/charities-claims/chris", request)
        .thenReturn(
          BAD_REQUEST,
          Json.obj("errorCode" -> "UPDATED_BY_ANOTHER_USER")
        )

      connector.submitClaim("claim-1", "1234567890", "cy").failed.futureValue shouldBe a[UpdatedByAnotherUserException]
    }
  }

  "getSubmissionClaimSummary" should {

    "return submission summary response when backend returns 200" in {

      val response = SubmissionSummaryResponse(
        ClaimDetails("test charity", "test ref", "2026-04-07T11:34:21.147Z", "Mr John"),
        None,
        None,
        None,
        None,
        "sub ref"
      )

      when(GET, "/charities-claims/submission-summary/claim-1")
        .thenReturn(OK, response)

      val result = connector.getSubmissionClaimSummary("claim-1").futureValue

      result shouldBe response
    }

    "throw an exception when backend returns 404" in {

      when(GET, "/charities-claims/submission-summary/claim-404")
        .thenReturn(NOT_FOUND)

      connector
        .getSubmissionClaimSummary("claim-404")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
  }

  "hasUnsubmittedClaim" should {

    "return true when backend returns 204" in {
      when(GET, "/charities-claims/claims/charities/123/unsubmitted")
        .thenReturn(NO_CONTENT)

      val result = connector.hasUnsubmittedClaim("123").futureValue

      result shouldBe true
    }

    "return false when backend returns 404" in {
      when(GET, "/charities-claims/claims/charities/123/unsubmitted")
        .thenReturn(NOT_FOUND)

      val result = connector.hasUnsubmittedClaim("123").futureValue

      result shouldBe false
    }

    "throw an exception when backend returns 500" in {

      when(GET, "/charities-claims/claims/charities/123/unsubmitted")
        .thenReturn(INTERNAL_SERVER_ERROR)

      connector
        .hasUnsubmittedClaim("123")
        .failed
        .futureValue(
          timeout = Timeout(Span(retryTimeSeconds, Seconds))
        ) shouldBe a[Exception]
    }
  }
}
