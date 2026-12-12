package mianjingbay.forum.web.hook.filter;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.UserPwdLoginReq;
import mianjingbay.forum.core.mdc.MdcUtil;
import mianjingbay.forum.core.util.EnvUtil;
import mianjingbay.forum.core.util.SessionUtil;
import mianjingbay.forum.service.statistics.service.StatisticsSettingService;
import mianjingbay.forum.service.user.service.LoginService;
import mianjingbay.forum.web.front.login.pwd.LoginRestController;
import mianjingbay.forum.web.global.ForumExceptionHandler;
import mianjingbay.forum.web.global.GlobalInitService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.ServletException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class ReqRecordFilterRegistrationTest {
    private static final String INVITE_MARKER = "invite-fixture-secret";
    private static final String BODY_MARKER = "body-fixture-secret";
    private static final long USER_ID = 9876543210123456L;

    private final List<Logger> loggers = Arrays.asList(
            (Logger) LoggerFactory.getLogger("req"),
            (Logger) LoggerFactory.getLogger(ReqRecordFilter.class),
            (Logger) LoggerFactory.getLogger(ForumExceptionHandler.class),
            (Logger) LoggerFactory.getLogger(SessionUtil.class));
    private final ListAppender<ILoggingEvent> output = new ListAppender<>();

    private ReqRecordFilter filter;
    private LoginService loginService;
    private MockMvc mvc;
    private String traceId;
    private EnvUtil.EnvEnum previousEnv;

    @BeforeEach
    void setUp() {
        previousEnv = (EnvUtil.EnvEnum) ReflectionTestUtils.getField(EnvUtil.class, "env");
        ReflectionTestUtils.setField(EnvUtil.class, "env", EnvUtil.EnvEnum.TEST);
        output.start();
        loggers.forEach(logger -> logger.addAppender(output));
        GlobalInitService globalInitService = mock(GlobalInitService.class);
        doAnswer(call -> {
            ReqInfoContext.ReqInfo info = call.getArgument(0);
            assertThat(info.getReferer()).isNull();
            assertThat(info.getPayload()).isNull();
            info.setUserId(USER_ID);
            traceId = MdcUtil.getTraceId();
            return null;
        }).when(globalInitService).initLoginUser(any());
        filter = new ReqRecordFilter();
        ReflectionTestUtils.setField(filter, "globalInitService", globalInitService);
        ReflectionTestUtils.setField(filter, "statisticsSettingService", mock(StatisticsSettingService.class));

        loginService = mock(LoginService.class);
        LoginRestController controller = new LoginRestController();
        ReflectionTestUtils.setField(controller, "loginService", loginService);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setHandlerExceptionResolvers(new ForumExceptionHandler())
                .addFilters(filter)
                .build();
    }

    @AfterEach
    void tearDown() {
        ReflectionTestUtils.setField(EnvUtil.class, "env", previousEnv);
        loggers.forEach(logger -> logger.detachAppender(output));
        output.stop();
    }

    @Test
    void omitsRegistrationQueryPayloadAndRefererFromRequestLogs() throws Exception {
        when(loginService.registerByUserPwd(any())).thenAnswer(call -> {
            UserPwdLoginReq request = call.getArgument(0);
            assertThat(request.getPassword()).isEqualTo(BODY_MARKER);
            assertThat(request.getInvitationCode()).isEqualTo(INVITE_MARKER);
            return "test-session";
        });
        ReflectionTestUtils.setField(EnvUtil.class, "env", EnvUtil.EnvEnum.PROD);
        MockHttpServletResponse response = mvc.perform(registrationRequest().header("Host", "127.0.0.1"))
                .andReturn().getResponse();

        assertThat(response.getContentAsString()).contains(Long.toString(USER_ID));
        assertSafeLogs();
        assertThat(output.list).anySatisfy(event ->
                assertThat(event.getFormattedMessage()).contains("/login/register", "traceId=" + traceId));
        assertThat(output.list).anySatisfy(event ->
                assertThat(event.getFormattedMessage()).contains("Cookie domain fallback"));
    }

    @Test
    void logsBindingFailureWithoutLoggingTheRejectedValueOrTheRequest() throws Exception {
        mvc.perform(registrationRequest().param("userId", USER_ID + "-" + INVITE_MARKER));

        verifyNoInteractions(loginService);
        assertSafeFailure("BindException", "code=");
    }

    @Test
    void logsBusinessFailureDuringPlanetBindingWithOnlySafeDiagnostics() throws Exception {
        when(loginService.registerByUserPwd(any())).thenThrow(ExceptionUtil.of(
                StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "test failure " + INVITE_MARKER + " " + USER_ID));
        mvc.perform(registrationRequest().param("starNumber", "42"));

        assertSafeFailure("ForumException", "code=" + StatusEnum.ILLEGAL_ARGUMENTS_MIXED.getCode());
    }

    @Test
    void logsDatabaseFailureWithoutSqlParametersExceptionMessagesOrStackTraces() throws Exception {
        SQLException cause = new SQLException("Duplicate entry " + INVITE_MARKER + " " + USER_ID, "23000", 1062);
        when(loginService.registerByUserPwd(any())).thenThrow(new DataIntegrityViolationException(
                "SQL parameters " + INVITE_MARKER + " " + USER_ID, cause));
        mvc.perform(registrationRequest());

        assertSafeFailure("DataIntegrityViolationException", "cause=java.sql.SQLException", "dbCode=1062");
    }

    @Test
    void anExceptionEscapingMvcDoesNotPassTheOriginalThrowableToTheServletContainer() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThatThrownBy(() -> filter.doFilter(registrationRequest().buildRequest(new MockServletContext()),
                response, (request, reply) -> {
                    throw new ServletException(INVITE_MARKER + " " + USER_ID);
                }))
                .isInstanceOf(ServletException.class)
                .hasNoCause()
                .hasMessageContaining("traceId=")
                .hasMessageNotContaining(INVITE_MARKER)
                .hasMessageNotContaining(Long.toString(USER_ID));
        assertSafeLogs();
    }

    private MockHttpServletRequestBuilder registrationRequest() {
        return post("/app/login/register/").contextPath("/app")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Referer", "https://example.invalid/join?invitationCode=" + INVITE_MARKER + "&userId=" + USER_ID)
                .queryParam("invitationCode", INVITE_MARKER)
                .content("username=sample-user&password=" + BODY_MARKER);
    }

    private void assertSafeLogs() {
        assertThat(traceId).isNotBlank();
        assertThat(output.list).isNotEmpty().allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(
                    INVITE_MARKER, BODY_MARKER, Long.toString(USER_ID), "https://example.invalid");
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    private void assertSafeFailure(String... diagnostics) {
        assertSafeLogs();
        assertThat(output.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("Registration failed", "traceId=" + traceId).contains(diagnostics));
    }
}
