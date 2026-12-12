package mianjingbay.forum.service.user.service.user;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.user.LoginTypeEnum;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.user.UserPwdLoginReq;
import mianjingbay.forum.service.user.repository.dao.UserAiDao;
import mianjingbay.forum.service.user.repository.dao.UserDao;
import mianjingbay.forum.service.user.repository.entity.UserDO;
import mianjingbay.forum.service.user.service.RegisterService;
import mianjingbay.forum.service.user.service.UserAiService;
import mianjingbay.forum.service.user.service.UserService;
import mianjingbay.forum.service.user.service.help.StarNumberHelper;
import mianjingbay.forum.service.user.service.help.UserPwdEncoder;
import mianjingbay.forum.service.user.service.help.UserSessionHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LoginServiceImplRegistrationTest {
    @Mock private UserDao userDao;
    @Mock private UserAiDao userAiDao;
    @Mock private StarNumberHelper starNumberHelper;
    @Mock private RegisterService registerService;
    @Mock private UserSessionHelper userSessionHelper;
    @Mock private UserService userService;
    @Mock private UserAiService userAiService;
    @Mock private UserPwdEncoder userPwdEncoder;
    @InjectMocks private LoginServiceImpl loginService;

    @BeforeEach
    void setRequestContext() {
        ReqInfoContext.addReqInfo(new ReqInfoContext.ReqInfo());
    }

    @AfterEach
    void clearRequestContext() {
        ReqInfoContext.clear();
    }

    @Test
    void registersOrdinaryAccountWithoutStarAndUsesPasswordIdentity() {
        UserPwdLoginReq request = credentials()
                .setUserId(42L)
                .setLoginType(LoginTypeEnum.WECHAT.getType())
                .setThirdAccountId("external-account")
                .setStarExpireTime(100L);
        when(registerService.registerByUserNameAndPassword(any())).thenReturn(123L);
        when(userSessionHelper.genSession(123L, "applicant", LoginTypeEnum.USER_PWD.getType())).thenReturn("session");

        assertThat(loginService.registerByUserPwd(request)).isEqualTo("session");
        assertThat(ReqInfoContext.getReqInfo().getUserId()).isEqualTo(123L);
        ArgumentCaptor<UserPwdLoginReq> saved = ArgumentCaptor.forClass(UserPwdLoginReq.class);
        verify(registerService).registerByUserNameAndPassword(saved.capture());
        assertThat(saved.getValue()).isEqualTo(credentials());
        verify(userAiDao).checkInvitationCode(null);
        verifyNoInteractions(starNumberHelper, userService, userAiService, userDao);
    }

    @Test
    void checksTheSameInvitationPolicyBeforeOrdinaryRegistrationOrStarBinding() {
        String legacy = "1F55001";
        doThrow(ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "邀请码已失效"))
                .when(userAiDao).checkInvitationCode(legacy);

        assertThrows(ForumException.class,
                () -> loginService.registerByUserPwd(credentials().setInvitationCode(legacy)));
        ReqInfoContext.getReqInfo().setUserId(123L);
        assertThrows(ForumException.class, () -> loginService.registerByUserPwd(
                credentials().setStarNumber("42").setInvitationCode(legacy)));
        verifyNoInteractions(registerService, starNumberHelper, userService, userAiService);
    }

    @Test
    void rejectsPlainRegistrationForAnAuthenticatedSession() {
        ReqInfoContext.getReqInfo().setUserId(123L);

        assertThrows(ForumException.class, () -> loginService.registerByUserPwd(credentials()));
        verifyNoInteractions(registerService, userService, userAiService, userSessionHelper);
    }

    @Test
    void stillValidatesAndNormalizesExplicitMembershipBeforeBinding() {
        ReqInfoContext.getReqInfo().setUserId(123L);
        ReqInfoContext.getReqInfo().setSession("existing");
        when(starNumberHelper.checkStarNumber("00042")).thenReturn(true);
        UserPwdLoginReq request = credentials().setStarNumber("42");

        assertThat(loginService.registerByUserPwd(request)).isEqualTo("existing");

        verify(userAiDao).getByStarNumber("00042");
        verify(userService).bindUserInfo(credentials().setStarNumber("00042").setUserId(123L));
        verifyNoInteractions(registerService);
    }

    @Test
    void doesNotFallBackToOrdinaryRegistrationForInvalidMembership() {
        when(starNumberHelper.checkStarNumber("09999")).thenReturn(false);

        ForumException failure = assertThrows(ForumException.class,
                () -> loginService.registerByUserPwd(credentials().setStarNumber("9999")));
        assertThat(failure.getStatus().getCode()).isEqualTo(StatusEnum.USER_STAR_NOT_EXISTS.getCode());
        verifyNoInteractions(registerService);
    }

    @Test
    void passwordLoginStillUsesStoredLoginNameAndInitializesAccountWithoutAStar() {
        UserDO historical = new UserDO();
        historical.setId(80001L);
        historical.setPassword("encoded");
        when(userDao.getUserByUserName("applicant")).thenReturn(historical);
        when(userPwdEncoder.match("sample-password", "encoded")).thenReturn(true);
        when(userSessionHelper.genSession(80001L, "applicant", LoginTypeEnum.USER_PWD.getType())).thenReturn("session");

        assertThat(loginService.loginByUserPwd("applicant", "sample-password")).isEqualTo("session");
        verify(userAiService).initOrUpdateAiInfo(credentials().setUserId(80001L));
        verifyNoInteractions(starNumberHelper, registerService);
    }

    private UserPwdLoginReq credentials() {
        return new UserPwdLoginReq().setUsername("applicant").setPassword("sample-password");
    }
}
