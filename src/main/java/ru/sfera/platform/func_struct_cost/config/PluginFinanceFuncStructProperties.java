package ru.sfera.platform.func_struct_cost.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.List;

@Setter
@Getter
@Configuration
@ConfigurationProperties(prefix = "ru.sfera.platform.finance.func-struct")
public class PluginFinanceFuncStructProperties {

    private BigDecimal utilizationRate;
    private List<String> notCollectedFuncPositionStatuses;
}


