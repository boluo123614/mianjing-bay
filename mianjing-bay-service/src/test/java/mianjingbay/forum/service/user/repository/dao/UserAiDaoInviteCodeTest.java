package mianjingbay.forum.service.user.repository.dao;

import mianjingbay.forum.api.model.enums.user.UserAIStatEnum;
import mianjingbay.forum.api.model.enums.user.UserAiStrategyEnum;
import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.service.user.converter.UserAiConverter;
import mianjingbay.forum.service.user.repository.entity.UserAiDO;
import mianjingbay.forum.service.user.repository.entity.UserDO;
import mianjingbay.forum.service.user.repository.mapper.UserAiMapper;
import mianjingbay.forum.service.user.service.help.InviteCodeGenerator;
import mianjingbay.forum.service.user.service.help.InviteRedemptionPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAiDaoInviteCodeTest {
    private static final String FIRST_CODE = "R23456789ABCDE";
    private static final String SECOND_CODE = "RABCDEFGHJKLMN";
    private static final String INVITER_CODE = "R3456789ABCDEF";

    @Mock private UserAiMapper userAiMapper;
    @Mock private UserDao userDao;
    @Mock private InviteCodeGenerator inviteCodeGenerator;
    @InjectMocks private UserAiDao dao;

    @BeforeEach
    void useDefaultRedemptionPolicy() {
        ReflectionTestUtils.setField(dao, "inviteRedemptionPolicy", new InviteRedemptionPolicy(new MockEnvironment()));
    }

    @Test
    void retriesOnlyTheInsertAfterAnInviteCodeCollision() {
        UserAiDO account = ordinaryAccount();
        enableRedemption();
        UserAiDO inviter = new UserAiDO().setUserId(701L).setInviteCode(INVITER_CODE);
        inviter.setId(16L);
        when(userAiMapper.selectOne(any())).thenReturn(inviter);
        when(inviteCodeGenerator.generate()).thenReturn(FIRST_CODE, SECOND_CODE);

        when(userAiMapper.update(isNull(), any())).thenReturn(1);
        when(userAiMapper.recordInviteIssuance(123L, SECOND_CODE)).thenReturn(1);
        List<String> attemptedCodes = new ArrayList<>();
        doAnswer(call -> {
            UserAiDO candidate = call.getArgument(0);
            attemptedCodes.add(candidate.getInviteCode());
            if (attemptedCodes.size() == 1) {
                throw duplicate("user_ai.uk_user_ai_invite_code");
            }
            candidate.setId(123L);
            return 1;
        }).when(userAiMapper).insert(account);

        dao.saveOrUpdateAiBindInfo(account, INVITER_CODE);

        assertThat(attemptedCodes).containsExactly(FIRST_CODE, SECOND_CODE);
        assertThat(account.getInviterUserId()).isEqualTo(701L);
        assertThat(account.getState()).isEqualTo(UserAIStatEnum.IGNORE.getCode());
        assertThat(UserAiStrategyEnum.INVITE_USER.match(account.getStrategy())).isTrue();
        verify(userAiMapper).update(isNull(), any());
        verify(userAiMapper).recordInviteIssuance(123L, SECOND_CODE);
    }

    @Test
    void rejectsUnknownOrUnverifiedRandomFormatAtTheWriteBoundary() {
        enableRedemption();
        UserAiDO account = UserAiConverter.initAi(42L);

        assertThrows(ForumException.class, () -> dao.saveOrUpdateAiBindInfo(account, INVITER_CODE));

        verify(userAiMapper, never()).update(isNull(), any());
        verify(userAiMapper, never()).insert(any(UserAiDO.class));
        verifyNoInteractions(inviteCodeGenerator);
    }

    @Test
    void refusesLegacyAndMalformedCodesBeforeQuerying() {
        enableRedemption();
        for (String invalid : new String[]{"1F55001", "M7AB", " ", "r23456789ABCDE", "R23456789ABCDE ", "R0123456789ABC"}) {
            assertThrows(ForumException.class, () -> dao.checkInvitationCode(invalid));
        }
        verifyNoInteractions(userAiMapper);
    }

    @Test
    void usesTheDefaultClosedGateWhileOmittingACodeStillWorks() {
        dao.checkInvitationCode(null);
        dao.checkInvitationCode("");
        assertThrows(ForumException.class, () -> dao.checkInvitationCode(INVITER_CODE));
        assertThrows(ForumException.class, () -> dao.saveOrUpdateAiBindInfo(
                UserAiConverter.initAi(42L), INVITER_CODE));
        verifyNoInteractions(userAiMapper);
    }

    private void enableRedemption() {
        ReflectionTestUtils.setField(dao, "inviteRedemptionPolicy", new InviteRedemptionPolicy(
                new MockEnvironment().withProperty(InviteRedemptionPolicy.PROPERTY, "true")));
    }

    @Test
    void doesNotRetryAnUnrelatedUniqueKeyFailure() {
        UserAiDO account = ordinaryAccount();
        when(inviteCodeGenerator.generate()).thenReturn(FIRST_CODE);
        when(userAiMapper.insert(account)).thenThrow(duplicate("user_ai.PRIMARY"));

        assertThrows(DuplicateKeyException.class, () -> dao.saveOrUpdateAiBindInfo(account));

        verify(inviteCodeGenerator).generate();
    }

    @Test
    void stopsAfterFiveInviteCodeCollisions() {
        UserAiDO account = ordinaryAccount();
        when(inviteCodeGenerator.generate()).thenReturn(FIRST_CODE);
        when(userAiMapper.insert(account)).thenThrow(duplicate("user_ai.uk_user_ai_invite_code"));

        assertThrows(IllegalStateException.class, () -> dao.saveOrUpdateAiBindInfo(account));

        verify(inviteCodeGenerator, times(5)).generate();
    }

    private UserAiDO ordinaryAccount() {
        when(userDao.getUserByUserId(42L)).thenReturn(new UserDO());
        return UserAiConverter.initAi(42L);
    }

    private DuplicateKeyException duplicate(String key) {
        return new DuplicateKeyException("Insert failed",
                new SQLIntegrityConstraintViolationException("Duplicate entry for key '" + key + "'", "23000", 1062));
    }
}
