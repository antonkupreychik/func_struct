package ru.sfera.platform.func_struct_cost.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import ru.sfera.platform.team.common.auth.config.TokenConfig;
import ru.sfera.platform.team.common.auth.config.TrustStoreConfig;
import ru.sfera.platform.team.common.auth.model.dto.StoreProperties;
import ru.sfera.platform.team.common.auth.model.dto.TokenProperties;


@Getter
@Setter
@Configuration
@ConfigurationProperties("sfera.calendar")
public class FuncStructureCostCalendarServiceConfig implements TrustStoreConfig, TokenConfig {

    private String url;
    private String calendarEndpoint;

    private TokenProperties tokenProperties;
    private TokenProperties defaultTokenProperties;
    private StoreProperties trustStore;
    private StoreProperties defaultTrustStore;

}
