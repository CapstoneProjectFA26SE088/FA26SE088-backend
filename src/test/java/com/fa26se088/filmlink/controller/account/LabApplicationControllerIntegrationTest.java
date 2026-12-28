package com.fa26se088.filmlink.controller.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.notification.EmailClient;
import com.fa26se088.filmlink.dto.account.request.SubmitLabApplicationRequest;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.LabApplicationStatus;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.repository.account.LabRegistrationApplicationRepository;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmFormatRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmProcessRepository;
import com.fa26se088.filmlink.repository.masterdata.ServiceTypeRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LabApplicationControllerIntegrationTest {

    private static final String API_PATH = "/api/v1/public/lab-applications";

    @Autowired
    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    @Autowired
    private LabRegistrationApplicationRepository applicationRepository;
    @Autowired
    private ServiceTypeRepository serviceTypeRepository;
    @Autowired
    private FilmProcessRepository filmProcessRepository;
    @Autowired
    private FilmFormatRepository filmFormatRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private UserAccountRepository userAccountRepository;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private EmailClient emailClient;

    private Long activeServiceTypeId;
    private Long activeFilmProcessId;
    private Long activeFilmFormatId;
    private final List<Long> createdApplicationIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        activeServiceTypeId = serviceTypeRepository.findAll().getFirst().getId();
        activeFilmProcessId = filmProcessRepository.findAll().getFirst().getId();
        activeFilmFormatId = filmFormatRepository.findAll().getFirst().getId();
    }

    @AfterEach
    void tearDown() {
        if (!createdApplicationIds.isEmpty()) {
            applicationRepository.deleteAllById(createdApplicationIds);
            createdApplicationIds.clear();
        }
    }

    @Test
    @DisplayName("TC-F02-01 & TC-SM02-01: Guest nộp đơn đăng ký lab thành công -> 201 Created & PENDING_REVIEW")
    void submitApplication_validData_createsPendingReviewApplication() throws Exception {
        SubmitLabApplicationRequest request = new SubmitLabApplicationRequest(
                "Film Club Saigon",
                "0312345678",
                "456 Le Loi",
                "Quan 1",
                "TP Ho Chi Minh",
                "info@filmclub.vn",
                "0912345678",
                Set.of(activeServiceTypeId),
                Set.of(activeFilmProcessId),
                Set.of(activeFilmFormatId));

        MockMultipartFile dataPart = new MockMultipartFile(
                "data",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(request));

        MockMultipartFile doc1 = new MockMultipartFile(
                "documents",
                "business_license.pdf",
                "application/pdf",
                "%PDF-1.4 test document 1".getBytes(StandardCharsets.UTF_8));

        MockMultipartFile doc2 = new MockMultipartFile(
                "documents",
                "id_card.png",
                "image/png",
                new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3 });

        String responseBody = mockMvc
                .perform(
                        multipart(API_PATH)
                                .file(dataPart)
                                .file(doc1)
                                .file(doc2)
                                .param("documentTypes", "BUSINESS_LICENSE", "OTHER"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.applicationCode").value(matchesPattern("^LA[0-9]{6}[0-9A-Z]{6}$")))
                .andExpect(jsonPath("$.labName").value("Film Club Saigon"))
                .andExpect(jsonPath("$.taxCode").value("0312345678"))
                .andExpect(jsonPath("$.status").value(LabApplicationStatus.PENDING_REVIEW.name()))
                .andExpect(jsonPath("$.isDuplicateSuspected").value(false))
                .andExpect(jsonPath("$.documents.length()").value(2))
                .andExpect(jsonPath("$.documents[0].documentType").value("BUSINESS_LICENSE"))
                .andExpect(jsonPath("$.documents[1].documentType").value("OTHER"))
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        createdApplicationIds.add(objectMapper.readTree(responseBody).get("id").asLong());

        verify(emailClient).send(eq("info@filmclub.vn"), anyString(), anyString());
    }

    @Test
    @DisplayName("Guest tra cứu đơn đăng ký theo application_code thành công")
    void getApplicationByCode_success() throws Exception {
        SubmitLabApplicationRequest request = new SubmitLabApplicationRequest(
                "Da Nang Film Lab",
                "0412345678",
                "789 Bach Dang",
                "Hai Chau",
                "Da Nang",
                "contact@danangfilmlab.com",
                "0987654321",
                Set.of(activeServiceTypeId),
                Set.of(activeFilmProcessId),
                Set.of(activeFilmFormatId));

        MockMultipartFile dataPart = new MockMultipartFile(
                "data",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(request));

        MockMultipartFile doc = new MockMultipartFile(
                "documents",
                "license.pdf",
                "application/pdf",
                "%PDF-1.4 sample content".getBytes(StandardCharsets.UTF_8));

        String responseBody = mockMvc
                .perform(multipart(API_PATH).file(dataPart).file(doc).param("documentTypes", "BUSINESS_LICENSE"))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        JsonNode responseNode = objectMapper.readTree(responseBody);
        createdApplicationIds.add(responseNode.get("id").asLong());
        String appCode = responseNode.get("applicationCode").asText();

        mockMvc
                .perform(get(API_PATH + "/" + appCode))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationCode").value(appCode))
                .andExpect(jsonPath("$.labName").value("Da Nang Film Lab"))
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"));
    }

    /**
     * TC-F02-03 (UC07): Guest nộp đơn 6 tài liệu, rồi 1 file PDF 12 MB, rồi thiếu mã số thuế → mỗi
     * lần bị từ chối kèm lỗi theo trường ({@code field} / {@code errors[].field}), không lưu đơn nào.
     * Dùng soft assertion để báo đủ mọi ý sai trong một lần chạy.
     */
    @Test
    @DisplayName("TC-F02-03: Nộp đơn 6 tài liệu / file 12 MB / thiếu mã số thuế -> mỗi lần bị từ chối kèm lỗi theo trường, không lưu")
    void tcF0203_invalidSubmissionsRefusedWithFieldErrors() throws Exception {
        String labName = "TC F0203 Lab " + System.nanoTime();

        MockMultipartHttpServletRequestBuilder sixDocs =
                multipart(API_PATH).file(dataPart(labName, "0312345679"));
        for (int i = 0; i < 6; i++) {
            sixDocs.file(pdf("doc" + i + ".pdf", 100));
        }
        MockHttpServletResponse sixDocsResponse = mockMvc.perform(sixDocs).andReturn().getResponse();
        MockHttpServletResponse bigFileResponse =
                mockMvc.perform(
                                multipart(API_PATH)
                                        .file(dataPart(labName, "0312345679"))
                                        .file(pdf("big.pdf", 12 * 1024 * 1024))
                                        .param("documentTypes", "BUSINESS_LICENSE"))
                        .andReturn()
                        .getResponse();
        MockHttpServletResponse noTaxCodeResponse =
                mockMvc.perform(
                                multipart(API_PATH)
                                        .file(dataPart(labName, null))
                                        .file(pdf("license.pdf", 100))
                                        .param("documentTypes", "BUSINESS_LICENSE"))
                        .andReturn()
                        .getResponse();

        SoftAssertions softly = new SoftAssertions();
        softly.assertThat(sixDocsResponse.getStatus()).as("6 tài liệu: status").isBetween(400, 499);
        softly.assertThat(fieldsOf(sixDocsResponse)).as("6 tài liệu: field, body=%s", body(sixDocsResponse)).contains("documents");
        softly.assertThat(bigFileResponse.getStatus()).as("12 MB: status").isBetween(400, 499);
        softly.assertThat(fieldsOf(bigFileResponse)).as("12 MB: field, body=%s", body(bigFileResponse)).contains("documents");
        softly.assertThat(noTaxCodeResponse.getStatus()).as("thiếu MST: status").isEqualTo(400);
        softly.assertThat(fieldsOf(noTaxCodeResponse)).as("thiếu MST: field, body=%s", body(noTaxCodeResponse)).contains("taxCode");
        softly.assertThat(applicationCount(labName)).as("không lưu đơn").isZero();
        softly.assertAll();
    }

    private static String body(MockHttpServletResponse response) throws Exception {
        return response.getContentAsString(StandardCharsets.UTF_8);
    }

    /** Tên trường lỗi trong ProblemDetail: property {@code field} hoặc {@code errors[].field}. */
    private List<String> fieldsOf(MockHttpServletResponse response) throws Exception {
        JsonNode body = objectMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8));
        List<String> fields = new ArrayList<>();
        if (body.hasNonNull("field")) {
            fields.add(body.get("field").asText());
        }
        if (body.has("errors")) {
            body.get("errors").forEach(error -> fields.add(error.path("field").asText()));
        }
        return fields;
    }

    private Integer applicationCount(String labName) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM lab_registration_applications WHERE lab_name = ?",
                Integer.class,
                labName);
    }

    private MockMultipartFile dataPart(String labName, String taxCode) throws Exception {
        SubmitLabApplicationRequest request = new SubmitLabApplicationRequest(
                labName,
                taxCode,
                "12 Ly Tu Trong",
                "Quan 1",
                "TP Ho Chi Minh",
                "f0203@filmclub.vn",
                "0912345678",
                Set.of(activeServiceTypeId),
                Set.of(activeFilmProcessId),
                Set.of(activeFilmFormatId));
        return new MockMultipartFile(
                "data", "", MediaType.APPLICATION_JSON_VALUE, objectMapper.writeValueAsBytes(request));
    }

    private static MockMultipartFile pdf(String name, int size) {
        byte[] content = new byte[size];
        java.util.Arrays.fill(content, (byte) 0x20);
        byte[] header = "%PDF-1.4".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, content, 0, header.length);
        return new MockMultipartFile("documents", name, "application/pdf", content);
    }

    @Test
    @DisplayName("Nộp đơn thiếu trường bắt buộc -> 400 Bad Request từ Validation")
    void submitApplication_missingFields_returns400() throws Exception {
        SubmitLabApplicationRequest invalidRequest = new SubmitLabApplicationRequest(
                "", // Tên trống
                "invalid-tax-code", // Mã số thuế sai regex
                "",
                "",
                "",
                "not-an-email",
                "",
                Set.of(),
                Set.of(),
                Set.of());

        MockMultipartFile dataPart = new MockMultipartFile(
                "data",
                "",
                MediaType.APPLICATION_JSON_VALUE,
                objectMapper.writeValueAsBytes(invalidRequest));

        MockMultipartFile doc = new MockMultipartFile(
                "documents",
                "test.pdf",
                "application/pdf",
                new byte[] { 1, 2 });

        mockMvc
                .perform(multipart(API_PATH).file(dataPart).file(doc).param("documentTypes", "BUSINESS_LICENSE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("P05-01 Thiếu BUSINESS_LICENSE -> 400 LAB_APPLICATION_LICENSE_REQUIRED; lệch độ dài documentTypes -> 400")
    void p05_submit_missingLicenseOrMismatchedDocumentTypes_returns400() throws Exception {
        mockMvc
                .perform(
                        multipart(API_PATH)
                                .file(dataPart("No License Lab", "0312345680"))
                                .file(pdf("other.pdf", 100))
                                .param("documentTypes", "OTHER"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("LAB_APPLICATION_LICENSE_REQUIRED"));

        mockMvc
                .perform(
                        multipart(API_PATH)
                                .file(dataPart("Mismatch Lab", "0312345681"))
                                .file(pdf("doc1.pdf", 100))
                                .file(pdf("doc2.pdf", 100))
                                .param("documentTypes", "BUSINESS_LICENSE"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("P05-02 Admin yêu cầu bổ sung -> AWAITING_INFORMATION (reviewed_at=NULL), Guest PUT cập nhật -> PENDING_REVIEW, sai email 404, version conflict 409")
    void p05_moreInfoFlow_endToEnd() throws Exception {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        UserAccount admin = new UserAccount();
        admin.setEmail("p05-admin-" + tag + "@test.com");
        admin.setPasswordHash("hashed");
        admin.setFullName("Admin P05");
        admin.setRole(UserAccountRole.ADMIN);
        admin.setStatus(UserAccountStatus.ACTIVE);
        admin.setEmailVerifiedAt(java.time.Instant.now());
        admin.setTermsAcceptedAt(java.time.Instant.now());
        admin = userAccountRepository.save(admin);
        String adminToken =
                jwtTokenProvider.generateAccessToken(admin.getId(), admin.getEmail(), UserAccountRole.ADMIN);

        String submitBody =
                mockMvc
                        .perform(
                                multipart(API_PATH)
                                        .file(dataPart("MoreInfo Lab " + tag, "0312345682"))
                                        .file(pdf("license.pdf", 100))
                                        .param("documentTypes", "BUSINESS_LICENSE"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        JsonNode created = objectMapper.readTree(submitBody);
        long appId = created.get("id").asLong();
        String appCode = created.get("applicationCode").asText();
        createdApplicationIds.add(appId);

        String detailBefore =
                mockMvc
                        .perform(
                                get("/api/v1/admin/lab-applications/{id}", appId)
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString(StandardCharsets.UTF_8);
        int version = objectMapper.readTree(detailBefore).get("version").asInt();

        // Stale version -> 409 LAB_APPLICATION_CONFLICT
        mockMvc
                .perform(
                        post("/api/v1/admin/lab-applications/{id}/information-requests", appId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"message": "Vui lòng bổ sung bản chụp rõ nét hơn của giấy phép.", "version": 99}
                                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("LAB_APPLICATION_CONFLICT"));

        // Valid request -> AWAITING_INFORMATION, reviewed_at = NULL
        mockMvc
                .perform(
                        post("/api/v1/admin/lab-applications/{id}/information-requests", appId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"message": "Vui lòng bổ sung bản chụp rõ nét hơn của giấy phép.", "version": %d}
                                        """
                                                .formatted(version)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_INFORMATION"))
                .andExpect(jsonPath("$.reviewedAt").doesNotExist())
                .andExpect(jsonPath("$.infoRequestNote").value("Vui lòng bổ sung bản chụp rõ nét hơn của giấy phép."));

        // Admin detail exposes documentType + signed url
        mockMvc
                .perform(
                        get("/api/v1/admin/lab-applications/{id}", appId)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.documents[0].documentType").value("BUSINESS_LICENSE"))
                .andExpect(jsonPath("$.documents[0].url").isNotEmpty());

        // Wrong contactEmail -> 404 (anti-enumeration)
        SubmitLabApplicationRequest wrongEmailReq =
                new SubmitLabApplicationRequest(
                        "MoreInfo Lab Updated",
                        "0312345682",
                        "12 Ly Tu Trong",
                        "Quan 1",
                        "TP Ho Chi Minh",
                        "wrong@filmclub.vn",
                        "0912345678",
                        Set.of(activeServiceTypeId),
                        Set.of(activeFilmProcessId),
                        Set.of(activeFilmFormatId));
        mockMvc
                .perform(
                        multipart(HttpMethod.PUT, API_PATH + "/" + appCode)
                                .file(
                                        new MockMultipartFile(
                                                "data",
                                                "",
                                                MediaType.APPLICATION_JSON_VALUE,
                                                objectMapper.writeValueAsBytes(wrongEmailReq))))
                .andExpect(status().isNotFound());

        // Matching contactEmail (case-insensitive) -> PENDING_REVIEW + infoUpdatedAt set
        SubmitLabApplicationRequest validUpdateReq =
                new SubmitLabApplicationRequest(
                        "MoreInfo Lab Updated " + tag,
                        "0312345682",
                        "12 Ly Tu Trong",
                        "Quan 1",
                        "TP Ho Chi Minh",
                        "F0203@FILMCLUB.VN",
                        "0912345678",
                        Set.of(activeServiceTypeId),
                        Set.of(activeFilmProcessId),
                        Set.of(activeFilmFormatId));
        mockMvc
                .perform(
                        multipart(HttpMethod.PUT, API_PATH + "/" + appCode)
                                .file(
                                        new MockMultipartFile(
                                                "data",
                                                "",
                                                MediaType.APPLICATION_JSON_VALUE,
                                                objectMapper.writeValueAsBytes(validUpdateReq))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.labName").value("MoreInfo Lab Updated " + tag))
                .andExpect(jsonPath("$.infoUpdatedAt").isNotEmpty());

        // PUT again when status is PENDING_REVIEW (not AWAITING_INFORMATION) -> 409
        mockMvc
                .perform(
                        multipart(HttpMethod.PUT, API_PATH + "/" + appCode)
                                .file(
                                        new MockMultipartFile(
                                                "data",
                                                "",
                                                MediaType.APPLICATION_JSON_VALUE,
                                                objectMapper.writeValueAsBytes(validUpdateReq))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("LAB_APPLICATION_ALREADY_REVIEWED"));

        assertThat(applicationCount("MoreInfo Lab Updated " + tag)).isEqualTo(1);
    }
}
