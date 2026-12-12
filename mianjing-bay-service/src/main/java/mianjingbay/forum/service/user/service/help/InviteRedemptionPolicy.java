package mianjingbay.forum.service.user.service.help;

import mianjingbay.forum.core.autoconf.DynamicConfigContainer;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.stereotype.Component;

@Component
public final class InviteRedemptionPolicy {
    public static final String PROPERTY = "mianjing-bay.invite.redemption-enabled";

    private final boolean enabled;

    public InviteRedemptionPolicy(ConfigurableEnvironment environment) {
        MutablePropertySources deploymentSources = new MutablePropertySources();
        environment.getPropertySources().forEach(source -> {
            // Boot's attached aggregate includes dbConfig too. Rebuild it from deployment sources only.
            if (!DynamicConfigContainer.DATABASE_PROPERTY_SOURCE.equals(source.getName())
                    && !ConfigurationPropertySources.isAttachedConfigurationPropertySource(source)) {
                deploymentSources.addLast(source);
            }
        });
        // Use the filtered sources for placeholder values as well as the canonical key.
        Binder binder = new Binder(ConfigurationPropertySources.from(deploymentSources),
                new PropertySourcesPlaceholdersResolver(deploymentSources));
        this.enabled = binder.bind(PROPERTY, Boolean.class).orElse(false);
    }

    public boolean isEnabled() {
        return enabled;
    }
}
