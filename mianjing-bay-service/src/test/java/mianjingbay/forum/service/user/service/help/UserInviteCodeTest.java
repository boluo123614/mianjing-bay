package mianjingbay.forum.service.user.service.help;

import mianjingbay.forum.api.model.enums.user.UserAIStatEnum;
import mianjingbay.forum.api.model.enums.user.UserAiStrategyEnum;
import mianjingbay.forum.service.chatai.bot.AiBots;
import mianjingbay.forum.api.model.vo.user.UserPwdLoginReq;
import mianjingbay.forum.service.user.repository.dao.UserAiDao;
import mianjingbay.forum.service.user.repository.entity.UserAiDO;
import mianjingbay.forum.service.user.service.ai.UserAiServiceImpl;
import mianjingbay.forum.service.user.service.conf.AiConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserInviteCodeTest {
    @Mock private UserAiDao accounts;
    @Mock private AiBots aiBots;
    @Mock private AiConfig aiConfig;
    @InjectMocks private UserAiServiceImpl service;

    @Test
    void generatesFourteenCharacterCodesWithSixtyFiveRandomBits() {
        InviteCodeGenerator generator = new InviteCodeGenerator();
        assertThat(InviteCodeGenerator.ALPHABET.chars().distinct().count()).isEqualTo(32);
        assertThat(InviteCodeGenerator.RANDOM_LENGTH).isEqualTo(13);
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 256; i++) {
            String code = generator.generate();
            assertThat(code).matches("R[2-9A-HJ-NP-Z]{13}");
            assertThat(codes.add(code)).isTrue();
        }
    }

    @Test
    void preservesQuotaCalculationForAnInvitedMemberWhoInvitesAnotherUser() {
        long userId = 42L;
        AiConfig.AiMaxChatNumStrategyConf quota = new AiConfig.AiMaxChatNumStrategyConf();
        quota.setStar(100);
        quota.setInvited(0.10f);
        quota.setInviteNum(0.20f);
        when(aiConfig.getMaxNum()).thenReturn(quota);
        int strategy = UserAiStrategyEnum.STAR_JAVA_GUIDE.getCondition()
                | UserAiStrategyEnum.INVITE_USER.getCondition();
        when(accounts.getOrInitAiInfo(userId)).thenReturn(new UserAiDO()
                .setState(UserAIStatEnum.FORMAL.getCode()).setStrategy(strategy).setInviteNum(1));

        assertThat(service.getMaxChatCnt(userId)).isEqualTo(132);
    }

    @Test
    void firstLoginCreatesAnUnboundAccountForALargeId() {
        long userId = 80001L;
        service.initOrUpdateAiInfo(new UserPwdLoginReq().setUserId(userId));

        verify(accounts).getByUserIdForUpdate(userId);
        ArgumentCaptor<UserAiDO> saved = ArgumentCaptor.forClass(UserAiDO.class);
        verify(accounts).saveOrUpdateAiBindInfo(saved.capture(), isNull());
        UserAiDO account = saved.getValue();
        assertThat(account.getStarNumber()).isEmpty();
        assertThat(account.getState()).isEqualTo(UserAIStatEnum.IGNORE.getCode());
        assertThat(account.getInviteCode()).isNull(); // Issued by the DAO when inserting the row.
    }

    @Test
    void keepsTheExistingInviteAndMembershipAfterConcurrentInitialization() {
        long userId = 80001L;
        UserAiDO existing = new UserAiDO().setUserId(userId).setInviteCode("1505001")
                .setStarNumber("00042").setState(UserAIStatEnum.FORMAL.getCode());
        when(accounts.getByUserIdForUpdate(userId)).thenReturn(existing);

        service.initOrUpdateAiInfo(new UserPwdLoginReq().setUserId(userId));

        verify(accounts).getByUserId(userId);
        verify(accounts).getByUserIdForUpdate(userId);
        verifyNoMoreInteractions(accounts);
        assertThat(existing.getInviteCode()).isEqualTo("1505001");
        assertThat(existing.getState()).isEqualTo(UserAIStatEnum.FORMAL.getCode());
    }
}
