package mianjingbay.forum.web.config;

import mianjingbay.forum.api.model.vo.config.GlobalConfigReq;
import mianjingbay.forum.core.autoconf.ConfigRefreshEventListener;
import mianjingbay.forum.core.autoconf.DynamicConfigContainer;
import mianjingbay.forum.core.autoconf.property.SpringValueProcessor;
import mianjingbay.forum.core.autoconf.property.SpringValueRegistry;
import mianjingbay.forum.core.util.SpringUtil;
import mianjingbay.forum.service.config.repository.dao.ConfigDao;
import mianjingbay.forum.service.config.repository.entity.GlobalConfigDO;
import mianjingbay.forum.service.config.service.impl.GlobalConfigServiceImpl;
import mianjingbay.forum.service.user.service.help.InviteRedemptionPolicy;
import mianjingbay.forum.web.admin.rest.GlobalConfigRestController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static mianjingbay.forum.service.user.service.help.InviteRedemptionPolicy.PROPERTY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InviteRedemptionPolicyTest {
    private static final String ENV_KEY = "MIANJING_BAY_INVITE_REDEMPTION_ENABLED";

    @Test
    void deploymentFalseWinsOverDatabaseTrue() {
        assertDeploymentValueWins(false);
    }

    @Test
    void deploymentTrueWinsOverDatabaseFalse() {
        assertDeploymentValueWins(true);
    }

    @Test
    void staysClosedWithoutDeploymentConfiguration() {
        assertThat(new InviteRedemptionPolicy(new MockEnvironment()).isEnabled()).isFalse();
        MockEnvironment environment = new MockEnvironment();
        attachDbValue(environment, PROPERTY, "true");
        assertThat(new InviteRedemptionPolicy(environment).isEnabled()).isFalse();
    }

    @Test
    void environmentVariableStillControlsTheApplicationYamlAndDbCannotSupplyItsPlaceholder() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        for (PropertySource<?> source : new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))) {
            environment.getPropertySources().addLast(source);
        }
        attachDbValue(environment, ENV_KEY, "true");
        assertThat(new InviteRedemptionPolicy(environment).isEnabled()).isFalse();

        environment.getPropertySources().addLast(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Collections.singletonMap(ENV_KEY, "true")));
        assertThat(new InviteRedemptionPolicy(environment).isEnabled()).isTrue();
    }

    @Test
    void externalSpringFileAndExplicitSpringArgumentsStillWork(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("deployment.yml");
        Files.write(file, ("mianjing-bay:\n  invite:\n    redemption-enabled: true\n")
                .getBytes(StandardCharsets.UTF_8));
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            MockEnvironment environment = new MockEnvironment()
                    .withProperty("spring.config.location", file.toUri().toString());
            context.setEnvironment(environment);
            new ConfigDataApplicationContextInitializer().initialize(context);
            assertThat(new InviteRedemptionPolicy(environment).isEnabled()).isTrue();

            environment.getPropertySources().addFirst(new SimpleCommandLinePropertySource("--" + PROPERTY + "=false"));
            assertThat(new InviteRedemptionPolicy(environment).isEnabled()).isFalse();
        }
    }

    @Test
    void dynamicReloadLeavesThePolicyUnchangedAndRefreshesOtherKeys() {
        AtomicReference<List<Map<String, Object>>> rows = new AtomicReference<>(dbRows("false", "before"));
        try (AnnotationConfigApplicationContext context = configContext(rows, mock(ConfigDao.class))) {
            DynamicConfigContainer dynamicConfig = context.getBean(DynamicConfigContainer.class);
            dynamicConfig.reloadConfig();
            rows.set(dbRows("true", "after"));
            dynamicConfig.reloadConfig();

            assertThat(context.getEnvironment().getProperty("example.dynamic-flag")).isEqualTo("after");
            assertThat(context.getEnvironment().getProperty(PROPERTY, Boolean.class)).isTrue();
            assertThat(context.getBean(InviteRedemptionPolicy.class).isEnabled()).isFalse();
        }
    }

    @Test
    void savingTheSameKeyThroughTheBackendCannotOpenRedemption() {
        AtomicReference<List<Map<String, Object>>> rows = new AtomicReference<>(Collections.emptyList());
        ConfigDao configDao = mock(ConfigDao.class);
        doAnswer(call -> {
            GlobalConfigDO saved = call.getArgument(0);
            rows.set(Collections.singletonList(dbRow(saved.getKey(), saved.getValue())));
            return null;
        }).when(configDao).save(any(GlobalConfigDO.class));
        try (AnnotationConfigApplicationContext context = configContext(rows, configDao)) {
            GlobalConfigReq request = new GlobalConfigReq();
            request.setKeywords(PROPERTY);
            request.setValue("true");
            context.getBean(GlobalConfigRestController.class).save(request);

            verify(configDao).save(any(GlobalConfigDO.class));
            assertThat(context.getEnvironment().getProperty(PROPERTY, Boolean.class)).isTrue();
            assertThat(context.getBean(InviteRedemptionPolicy.class).isEnabled()).isFalse();
            assertThat(SpringValueRegistry.registry).doesNotContainKey(PROPERTY);
        }
    }

    private void assertDeploymentValueWins(boolean deployed) {
        MockEnvironment environment = new MockEnvironment().withProperty(PROPERTY, Boolean.toString(deployed));
        attachDbValue(environment, PROPERTY, Boolean.toString(!deployed));
        assertThat(environment.getProperty(PROPERTY, Boolean.class)).isEqualTo(!deployed);
        assertThat(new InviteRedemptionPolicy(environment).isEnabled()).isEqualTo(deployed);
    }

    private void attachDbValue(MockEnvironment environment, String key, String value) {
        environment.getPropertySources().addFirst(new MapPropertySource(
                DynamicConfigContainer.DATABASE_PROPERTY_SOURCE, Collections.singletonMap(key, value)));
        ConfigurationPropertySources.attach(environment);
    }

    private AnnotationConfigApplicationContext configContext(
            AtomicReference<List<Map<String, Object>>> rows, ConfigDao configDao) {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.setEnvironment(new MockEnvironment().withProperty(PROPERTY, "false"));
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForList(anyString())).thenAnswer(call -> rows.get());
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.getBeanFactory().registerSingleton("configDao", configDao);
        context.register(DynamicConfigContainer.class, SpringUtil.class, SpringValueProcessor.class,
                ConfigRefreshEventListener.class, GlobalConfigServiceImpl.class,
                GlobalConfigRestController.class, InviteRedemptionPolicy.class);
        context.refresh();
        return context;
    }

    private List<Map<String, Object>> dbRows(String enabled, String other) {
        return Arrays.asList(dbRow(PROPERTY, enabled), dbRow("example.dynamic-flag", other));
    }

    private Map<String, Object> dbRow(String key, String value) {
        Map<String, Object> row = new HashMap<>();
        row.put("key", key);
        row.put("value", value);
        return row;
    }
}
