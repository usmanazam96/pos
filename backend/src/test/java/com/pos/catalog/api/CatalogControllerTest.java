package com.pos.catalog.api;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pos.access.application.AccessPolicyService.AuthorizationUnavailableException;
import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogModels.BrandInput;
import com.pos.catalog.application.CatalogModels.CategoryInput;
import com.pos.catalog.application.CatalogModels.Dimension;
import com.pos.catalog.application.CatalogModels.HistoryEntry;
import com.pos.catalog.application.CatalogModels.Kind;
import com.pos.catalog.application.CatalogModels.ManufacturerInput;
import com.pos.catalog.application.CatalogModels.Master;
import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.Page;
import com.pos.catalog.application.CatalogModels.Product;
import com.pos.catalog.application.CatalogModels.ProductInput;
import com.pos.catalog.application.CatalogModels.ProductMetadata;
import com.pos.catalog.application.CatalogModels.UnitInput;
import com.pos.catalog.application.CatalogModels.Variant;
import com.pos.catalog.application.CatalogQueryService;
import com.pos.catalog.application.CatalogSearchLimits.SearchThrottledException;
import com.pos.catalog.application.CatalogSearchModels.MatchType;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryItem;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryPage;
import com.pos.catalog.application.CatalogSearchModels.Request;
import com.pos.catalog.application.CatalogSearchUnavailableException;
import com.pos.catalog.application.CatalogService;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.CommandStorageUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.platform.outbox.TransactionalOutbox.OutboxUnavailableException;
import jakarta.servlet.ServletException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class CatalogControllerTest {

  private static final String ROOT = "/api/v1/catalog/";
  private static final UUID ID = UUID.fromString("a7c15f56-d11b-4da1-8fb4-d678773b0364");
  private static final UUID KEY = UUID.fromString("10c74212-2d3f-47c8-92b0-3b223ebf556b");
  private static final Instant AS_OF = Instant.parse("2026-01-01T00:00:00Z");

  private CatalogService service;
  private CatalogQueryService queryService;
  private MockMvc mvc;
  private JsonMapper json;

  @BeforeEach
  void setUp() {
    service = mock(CatalogService.class);
    queryService = mock(CatalogQueryService.class);
    json = JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    mvc = MockMvcBuilders.standaloneSetup(new CatalogController(service, queryService))
        .setControllerAdvice(new CatalogExceptionHandler())
        .setMessageConverters(new JacksonJsonHttpMessageConverter(json)).build();
  }

  @Test
  void barcodeValidationIsANoStoreReadWithoutACommandKey() throws Exception {
    var input = new CatalogService.BarcodeValidationInput("036000291452", "UPC_A");
    when(service.validateBarcode(input)).thenReturn(
        new com.pos.catalog.domain.RetailBarcode.Identity("UPC_A", "036000291452", "00036000291452"));
    mvc.perform(post(ROOT + "barcodes/validate").contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(input)))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.value").value("036000291452"))
        .andExpect(jsonPath("$.canonicalGtin14").value("00036000291452"));
    mvc.perform(post(ROOT + "barcodes/validate").param("unexpected", "x")
        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input)))
        .andExpect(status().isBadRequest());
    verify(service, times(1)).validateBarcode(input);
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"rawValue\":36000291452,\"symbology\":\"UPC_A\"}",
      "{\"rawValue\":\"036000291452\",\"symbology\":13}",
      "{\"rawValue\":\"036000291452\",\"symbology\":\"UPC_A\",\"tenantId\":\"forged\"}"})
  void barcodeValidationRejectsCoercionAndUnknownFields(String body) throws Exception {
    mvc.perform(post(ROOT + "barcodes/validate").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(service);
  }

  @ParameterizedTest
  @ValueSource(strings = {"manufacturers", "brands", "categories", "units", "products"})
  void createsEachResourceWithOriginalCommandVersionAndLocation(String resource) throws Exception {
    var result = new MutationResult(ID, 7, resource.equals("products") ? "DRAFT" : "READY");
    Object input = switch (resource) {
      case "manufacturers" -> {
        var value = new ManufacturerInput("ACME", "Acme Limited", "Acme", true);
        when(service.createManufacturer(KEY, value)).thenReturn(result);
        yield value;
      }
      case "brands" -> {
        var value = new BrandInput("Acme", null);
        when(service.createBrand(KEY, value)).thenReturn(result);
        yield value;
      }
      case "categories" -> {
        var value = new CategoryInput("Tools", null, null);
        when(service.createCategory(KEY, value)).thenReturn(result);
        yield value;
      }
      case "units" -> {
        var value = new UnitInput("EA", Dimension.COUNT, 0, false);
        when(service.createUnit(KEY, value)).thenReturn(result);
        yield value;
      }
      default -> {
        var value = new ProductInput("SKU-1", Map.of("en", "Hammer"), "Tool", null,
            null, null, ProductType.STOCKED_GOOD);
        when(service.createProduct(KEY, value)).thenReturn(result);
        yield value;
      }
    };
    for (var replay = 0; replay < 2; replay++) {
      uncached(mvc.perform(post(ROOT + resource).header("Idempotency-Key", KEY)
              .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input))))
          .andExpect(status().isCreated())
          .andExpect(header().string(HttpHeaders.LOCATION, ROOT + resource + "/" + ID))
          .andExpect(header().string(HttpHeaders.ETAG, "\"7\""))
          .andExpect(jsonPath("$.id").value(ID.toString()))
          .andExpect(jsonPath("$.version").value(7))
          .andExpect(jsonPath("$.status").value(result.status()))
          .andExpect(jsonPath("$.length()").value(3));
    }
  }

  @Test
  void patchesCategoryAndProductMetadataWithExactPreconditions() throws Exception {
    var category = new CategoryInput("Tools", ID, "Move");
    var metadata = new ProductMetadata(Map.of("en", "Hammer"), "Revised", ID, null, null, "Correct");
    when(service.updateCategory(ID, 0, KEY, category)).thenReturn(new MutationResult(ID, 1, "READY"));
    when(service.updateProduct(ID, Long.MAX_VALUE, KEY, metadata))
        .thenReturn(new MutationResult(ID, 8, "DRAFT"));

    uncached(mvc.perform(patch(ROOT + "categories/" + ID).header("Idempotency-Key", KEY)
            .header(HttpHeaders.IF_MATCH, "\"0\"").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(category))))
        .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
        .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
    uncached(mvc.perform(patch(ROOT + "products/" + ID).header("Idempotency-Key", KEY)
            .header(HttpHeaders.IF_MATCH, "\"" + Long.MAX_VALUE + "\"")
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(metadata))))
        .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"8\""))
        .andExpect(jsonPath("$.status").value("DRAFT"));
    verify(service).updateCategory(ID, 0, KEY, category);
    verify(service).updateProduct(ID, Long.MAX_VALUE, KEY, metadata);
  }

  @ParameterizedTest
  @CsvSource({"manufacturers, MANUFACTURER", "brands, BRAND", "categories, CATEGORY", "units, UNIT"})
  void listsOnlySupportedMastersAndPassesLiteralSearchToTheService(String resource, Kind kind) throws Exception {
    var page = new Page<Master>(List.of(), "next", AS_OF, "COMPLETE");
    when(service.masters(kind, null, null, null, 50, null)).thenReturn(page);
    when(service.masters(kind, "a_%B", false, null, 200, "opaque")).thenReturn(page);
    uncached(mvc.perform(get(ROOT + resource))).andExpect(status().isOk())
        .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.nextCursor").value("next"))
        .andExpect(jsonPath("$.asOf").isString()).andExpect(jsonPath("$.completeness").value("COMPLETE"));
    mvc.perform(get(ROOT + resource).param("q", "a_%B").param("active", "false")
            .param("limit", "200").param("cursor", "opaque"))
        .andExpect(status().isOk());
    verify(service).masters(kind, null, null, null, 50, null);
    verify(service).masters(kind, "a_%B", false, null, 200, "opaque");
  }

  @Test
  void categoryListsForwardOptionalParentAndLeaveBoundsToTheService() throws Exception {
    when(service.masters(Kind.CATEGORY, null, true, ID, 50, null))
        .thenReturn(new Page<>(List.of(), null, AS_OF, "COMPLETE"));
    when(service.masters(Kind.CATEGORY, null, null, null, 201, null))
        .thenThrow(new CatalogException("INVALID_QUERY", 400));
    mvc.perform(get(ROOT + "categories").param("parentId", ID.toString()).param("active", "true"))
        .andExpect(status().isOk());
    problem(mvc.perform(get(ROOT + "categories").param("limit", "201")), 400, "INVALID_QUERY", false);
    verify(service).masters(Kind.CATEGORY, null, true, ID, 50, null);
    verify(service).masters(Kind.CATEGORY, null, null, null, 201, null);
  }

  @ParameterizedTest
  @CsvSource({"manufacturers, MANUFACTURER", "brands, BRAND", "categories, CATEGORY", "units, UNIT"})
  void readsEachMasterWithVersionEtag(String resource, Kind kind) throws Exception {
    var master = new Master(ID, kind, "CODE", Map.of("en", "Name"), true, 9,
        null, List.of(), null, null, null, null);
    when(service.master(kind, ID)).thenReturn(master);
    uncached(mvc.perform(get(ROOT + resource + "/" + ID))).andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, "\"9\""))
        .andExpect(jsonPath("$.id").value(ID.toString()));
    verify(service).master(kind, ID);
  }

  @Test
  void readsProductDetailButDoesNotInstallProductSearchOrOtherWrites() throws Exception {
    when(service.product(ID)).thenReturn(new Product(ID, "SKU", Map.of("en", "Hammer"), "Tool",
        null, null, null, "DRAFT", ProductType.STOCKED_GOOD, 3, Map.of(), List.of()));
    uncached(mvc.perform(get(ROOT + "products/" + ID))).andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, "\"3\""))
        .andExpect(jsonPath("$.status").value("DRAFT"));
    mvc.perform(post(ROOT + "products/" + ID + "/activate")).andExpect(status().isNotFound());
    problem(mvc.perform(post(ROOT + "products/" + ID + "/variants")), 400, "INVALID_REQUEST", false);
    mvc.perform(post(ROOT + "variants/" + ID + "/prices")).andExpect(status().isNotFound());
    verify(service, times(1)).product(ID);
  }

  @Test
  void readsBoundedDraftDiscoveryWithOnlyTheDocumentedFilters() throws Exception {
    var variant = new Variant(KEY, ID, "00042-A", Map.of("size", "A"), ID, "DRAFT", 0);
    var item = new ProductDiscoveryItem(ID, "00042", Map.of("ur", "چاول"), "DRAFT", ProductType.STOCKED_GOOD,
        ID, null, null, List.of(variant), MatchType.EXACT_VARIANT_SKU);
    var page = new ProductDiscoveryPage(List.of(item), "opaque-next", AS_OF, "COMPLETE");
    var request = new Request("rice & flour", "CATALOG", "DRAFT", ID, null, null, 30, "opaque-next-in");
    when(queryService.products(request)).thenReturn(page);

    uncached(mvc.perform(get(ROOT + "products").param("q", "rice & flour").param("context", "CATALOG")
            .param("status", "DRAFT").param("categoryId", ID.toString()).param("limit", "30")
            .param("cursor", "opaque-next-in")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(ID.toString()))
        .andExpect(jsonPath("$.items[0].variants[0].id").value(KEY.toString()))
        .andExpect(jsonPath("$.items[0].matchType").value("EXACT_VARIANT_SKU"))
        .andExpect(jsonPath("$.nextCursor").value("opaque-next"));
    verify(queryService).products(request);
  }

  @Test
  void rejectsUnsupportedDuplicateAndMalformedDiscoveryParametersBeforeServiceCall() throws Exception {
    for (var name : new String[] {"barcode", "branchId", "supplierId", "customerId", "sort", "priceTierId"}) {
      problem(mvc.perform(get(ROOT + "products").param(name, "unsupported")), 400, "INVALID_QUERY", false);
    }
    problem(mvc.perform(get(ROOT + "products").param("q", "one", "two")), 400, "INVALID_QUERY", false);
    problem(mvc.perform(get(ROOT + "products").param("categoryId", "not-an-id")), 400, "INVALID_QUERY", false);
    problem(mvc.perform(get(ROOT + "products").param("q", "x".repeat(129))), 400, "INVALID_QUERY", false);
    verifyNoInteractions(queryService);
  }

  @Test
  void mapsSearchReadFailuresAndThrottlingWithoutWriteReplayInstructions() throws Exception {
    when(queryService.products(any(Request.class))).thenThrow(new CatalogSearchUnavailableException());
    var unavailable = uncached(mvc.perform(get(ROOT + "products"))).andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("CATALOG_SEARCH_UNAVAILABLE"))
        .andExpect(jsonPath("$.retryable").value(true)).andReturn().getResponse();
    assertEquals(false, unavailable.getContentAsString().contains("idempotency key"));

    when(queryService.products(any(Request.class))).thenThrow(new SearchThrottledException(17));
    uncached(mvc.perform(get(ROOT + "products"))).andExpect(status().isTooManyRequests())
        .andExpect(header().string(HttpHeaders.RETRY_AFTER, "17"))
        .andExpect(jsonPath("$.code").value("CATALOG_SEARCH_THROTTLED"))
        .andExpect(jsonPath("$.retryable").value(false));
  }

  @ParameterizedTest
  @CsvSource({"manufacturers, MANUFACTURER", "brands, BRAND", "categories, CATEGORY", "units, UNIT",
      "products, PRODUCT"})
  void readsHistoryWithBoundedPageArguments(String resource, Kind kind) throws Exception {
    var page = new Page<HistoryEntry>(List.of(), null, AS_OF, "COMPLETE");
    when(service.history(kind, ID, 50, null)).thenReturn(page);
    when(service.history(kind, ID, 200, "opaque")).thenReturn(page);
    uncached(mvc.perform(get(ROOT + resource + "/" + ID + "/history")))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    mvc.perform(get(ROOT + resource + "/" + ID + "/history").param("limit", "200").param("cursor", "opaque"))
        .andExpect(status().isOk());
    verify(service).history(kind, ID, 50, null);
    verify(service).history(kind, ID, 200, "opaque");
  }

  @ParameterizedTest
  @ValueSource(strings = {"manufacturers", "brands", "categories", "units", "products"})
  void requiresOneCanonicalUuidCommandKeyOnEveryCreate(String resource) throws Exception {
    problem(mvc.perform(post(ROOT + resource).contentType(MediaType.APPLICATION_JSON).content(commandBody(resource))),
        400, "IDEMPOTENCY_KEY_REQUIRED", false);
    for (var key : new String[] {"", "1-1-1-1-1", "bad-secret", KEY + "," + KEY}) {
      problem(mvc.perform(post(ROOT + resource).header("Idempotency-Key", key)
          .contentType(MediaType.APPLICATION_JSON).content(commandBody(resource))), 400, "INVALID_IDEMPOTENCY_KEY", false);
    }
    problem(mvc.perform(post(ROOT + resource).header("Idempotency-Key", KEY, KEY)
        .contentType(MediaType.APPLICATION_JSON).content(commandBody(resource))), 400, "INVALID_IDEMPOTENCY_KEY", false);
    verifyNoInteractions(service);
  }

  @ParameterizedTest
  @ValueSource(strings = {"categories", "products"})
  void requiresOneStrongQuotedNonnegativeLongOnPatches(String resource) throws Exception {
    var path = ROOT + resource + "/" + ID;
    problem(mvc.perform(patch(path).header("Idempotency-Key", KEY)
        .contentType(MediaType.APPLICATION_JSON).content("{}")), 428, "PRECONDITION_REQUIRED", false);
    for (var value : new String[] {"", "1", "W/\"1\"", "*", "\"-1\"", "\"+1\"", "\"1.0\"",
        "\"1\",\"2\"", "\"9223372036854775808\"", " \"1\""}) {
      problem(mvc.perform(patch(path).header("Idempotency-Key", KEY).header(HttpHeaders.IF_MATCH, value)
          .contentType(MediaType.APPLICATION_JSON).content("{}")), 400, "INVALID_PRECONDITION", false);
    }
    problem(mvc.perform(patch(path).header("Idempotency-Key", KEY).header(HttpHeaders.IF_MATCH, "\"1\"", "\"2\"")
        .contentType(MediaType.APPLICATION_JSON).content("{}")), 400, "INVALID_PRECONDITION", false);
    problem(mvc.perform(patch(path).header(HttpHeaders.IF_MATCH, "\"1\"")
        .contentType(MediaType.APPLICATION_JSON).content("{}")), 400, "IDEMPOTENCY_KEY_REQUIRED", false);
    verifyNoInteractions(service);
  }

  @Test
  void stalePatchReturnsVersionConflictAndRejectsUnsupportedCommandQueries() throws Exception {
    var input = new CategoryInput("Tools", null, "Correct");
    when(service.updateCategory(ID, 1, KEY, input)).thenThrow(new CatalogException("VERSION_CONFLICT", 412));
    problem(mvc.perform(patch(ROOT + "categories/" + ID).header("Idempotency-Key", KEY)
        .header(HttpHeaders.IF_MATCH, "\"1\"").contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(input))), 412, "VERSION_CONFLICT", false);
    verify(service).updateCategory(ID, 1, KEY, input);
    for (var resource : new String[] {"categories", "products"}) {
      problem(mvc.perform(patch(ROOT + resource + "/" + ID).header("Idempotency-Key", KEY)
          .header(HttpHeaders.IF_MATCH, "\"1\"").param("active", "true")
          .contentType(MediaType.APPLICATION_JSON).content("{}")), 400, "INVALID_QUERY", false);
    }
  }

  @ParameterizedTest
  @CsvSource({"manufacturers, manufacturerId", "brands, parentId", "categories, businessId", "units, dimension",
      "manufacturers, sort", "categories, includeInactive"})
  void rejectsUnsupportedListFilters(String resource, String parameter) throws Exception {
    problem(mvc.perform(get(ROOT + resource).param(parameter, "secret-value")), 400, "INVALID_QUERY", false);
    verifyNoInteractions(service);
  }

  @Test
  void rejectsInvalidDuplicateAndOversizedQueryValuesEverywhere() throws Exception {
    for (var parameter : new String[] {"q", "active", "limit", "cursor", "parentId"}) {
      problem(mvc.perform(get(ROOT + "categories").param(parameter, "a", "b")), 400, "INVALID_QUERY", false);
    }
    for (var active : new String[] {"", "TRUE", "1", "yes"}) {
      problem(mvc.perform(get(ROOT + "categories").param("active", active)), 400, "INVALID_QUERY", false);
    }
    for (var limit : new String[] {"", "-1", "1.5", "2147483648"}) {
      problem(mvc.perform(get(ROOT + "categories").param("limit", limit)), 400, "INVALID_QUERY", false);
    }
    problem(mvc.perform(get(ROOT + "categories").param("q", "x".repeat(129))), 400, "INVALID_QUERY", false);
    problem(mvc.perform(get(ROOT + "categories").param("parentId", "1-1-1-1-1")), 400, "INVALID_QUERY", false);
    for (var resource : new String[] {"manufacturers", "brands", "categories", "units", "products"}) {
      problem(mvc.perform(get(ROOT + resource + "/" + ID).param("includeCost", "true")), 400, "INVALID_QUERY", false);
      problem(mvc.perform(get(ROOT + resource + "/" + ID + "/history").param("q", "secret")), 400, "INVALID_QUERY", false);
      problem(mvc.perform(post(ROOT + resource).param("businessId", ID.toString()).header("Idempotency-Key", KEY)
          .contentType(MediaType.APPLICATION_JSON).content(commandBody(resource))), 400, "INVALID_QUERY", false);
    }
    verifyNoInteractions(service);
  }

  @Test
  void rejectsUnknownBodyFieldsAndMalformedTransportWithoutEchoingInput() throws Exception {
    for (var resource : new String[] {"manufacturers", "brands", "categories", "units", "products"}) {
      problem(mvc.perform(post(ROOT + resource).header("Idempotency-Key", KEY)
          .contentType(MediaType.APPLICATION_JSON).content("{\"tenantId\":\"private-secret\"}")),
          400, "INVALID_REQUEST", false);
    }
    for (var body : new String[] {"{", "{\"names\":[],\"sku\":\"private-secret\"}",
        "{\"type\":\"private-secret\"}"}) {
      problem(mvc.perform(post(ROOT + "products").header("Idempotency-Key", KEY)
          .contentType(MediaType.APPLICATION_JSON).content(body)), 400, "INVALID_REQUEST", false);
    }
    problem(mvc.perform(patch(ROOT + "products/" + ID).header("Idempotency-Key", KEY)
        .header(HttpHeaders.IF_MATCH, "\"1\"").contentType(MediaType.APPLICATION_JSON)
        .content("{\"sku\":\"private-secret\"}")), 400, "INVALID_REQUEST", false);
    problem(mvc.perform(get(ROOT + "products/private-secret")), 400, "INVALID_REQUEST", false);
    verifyNoInteractions(service);
  }

  @ParameterizedTest
  @MethodSource("failures")
  void mapsOnlyKnownFailuresToSanitizedProblemEnvelopes(
      RuntimeException failure, int expectedStatus, String code, boolean retryable) throws Exception {
    when(service.master(Kind.MANUFACTURER, ID)).thenThrow(failure);
    problem(mvc.perform(get(ROOT + "manufacturers/" + ID)), expectedStatus, code, retryable);
  }

  static Stream<Arguments> failures() {
    var privateCause = new IllegalStateException("private-secret SQL jdbc:postgresql://internal password");
    return Stream.of(
        Arguments.of(new CatalogException("VERSION_CONFLICT", 412), 412, "VERSION_CONFLICT", false),
        Arguments.of(new CatalogException("CATALOG_NOT_FOUND", 404), 404, "CATALOG_NOT_FOUND", false),
        Arguments.of(new CatalogValidationException("INVALID_CATEGORY"), 422, "INVALID_CATEGORY", false),
        Arguments.of(new IdempotencyConflictException(), 409, "IDEMPOTENCY_PAYLOAD_MISMATCH", false),
        Arguments.of(new AccessDeniedException("private-secret"), 403, "FORBIDDEN", false),
        Arguments.of(new AuthorizationUnavailableException(), 503, "CATALOG_UNAVAILABLE", true),
        Arguments.of(new AuditUnavailableException(privateCause), 503, "CATALOG_UNAVAILABLE", true),
        Arguments.of(new CommandStorageUnavailableException(privateCause), 503, "CATALOG_UNAVAILABLE", true),
        Arguments.of(new OutboxUnavailableException(privateCause), 503, "CATALOG_UNAVAILABLE", true),
        Arguments.of(new DataAccessResourceFailureException("private-secret", privateCause),
            503, "CATALOG_UNAVAILABLE", true));
  }

  @Test
  void adviceIsControllerScopedAndDoesNotSwallowProgrammingErrors() {
    var annotation = CatalogExceptionHandler.class.getAnnotation(RestControllerAdvice.class);
    assertEquals(List.of(CatalogController.class, CatalogBarcodeController.class, CatalogAliasController.class, CatalogMasterNameController.class, CatalogBrandController.class, CatalogVariantDetailController.class, CatalogPackController.class, CatalogLifecycleController.class, CatalogReadinessController.class), List.of(annotation.assignableTypes()));
    var unexpected = new IllegalStateException("private-secret");
    when(service.master(Kind.MANUFACTURER, ID)).thenThrow(unexpected);
    var thrown = assertThrows(ServletException.class, () -> mvc.perform(get(ROOT + "manufacturers/" + ID)));
    assertSame(unexpected, thrown.getCause());
  }

  private String commandBody(String resource) {
    return switch (resource) {
      case "manufacturers" -> "{\"code\":\"ACME\",\"legalName\":\"Acme\",\"displayName\":\"Acme\",\"active\":true}";
      case "units" -> "{\"code\":\"EA\",\"dimension\":\"COUNT\",\"precision\":0,\"fractionalAllowed\":false}";
      default -> "{}";
    };
  }

  private ResultActions uncached(ResultActions result) throws Exception {
    return result.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().string(HttpHeaders.VARY, HttpHeaders.COOKIE));
  }

  private void problem(ResultActions result, int expectedStatus, String code, boolean retryable) throws Exception {
    var response = uncached(result).andExpect(status().is(expectedStatus))
        .andExpect(jsonPath("$.keys()", containsInAnyOrder("code", "message", "fieldErrors", "correlationId", "retryable")))
        .andExpect(jsonPath("$.code").value(code)).andExpect(jsonPath("$.retryable").value(retryable))
        .andExpect(jsonPath("$.fieldErrors").isEmpty()).andExpect(jsonPath("$.message").isString())
        .andExpect(content().string(not(containsString("private-secret"))))
        .andExpect(content().string(not(containsString("SQL"))))
        .andReturn().getResponse();
    UUID.fromString(json.readTree(response.getContentAsString()).get("correlationId").asText());
    if (retryable) {
      assertEquals(true, response.getContentAsString().contains("same idempotency key"));
    }
  }
}
