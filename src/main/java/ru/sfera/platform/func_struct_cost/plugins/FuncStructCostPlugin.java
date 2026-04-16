package ru.sfera.platform.func_struct_cost.plugins;

import org.laxture.sbp.SpringBootPlugin;
import org.laxture.sbp.spring.boot.SbpJpaConfigurer;
import org.laxture.sbp.spring.boot.SpringBootstrap;
import org.laxture.sbp.spring.boot.configurer.SbpDataSourceConfigurer;
import org.laxture.sbp.spring.boot.configurer.SbpWebConfigurer;
import org.pf4j.PluginWrapper;
import org.springframework.boot.WebApplicationType;
import ru.sfera.platform.func_struct_cost.config.FuncStructureCostConfiguration;
import ru.sfera.platform.func_struct_cost.plugins.configurer.AsyncPluginConfigurer;
import ru.sfera.platform.func_struct_cost.plugins.configurer.CalendarPluginConfigurer;
import ru.sfera.platform.func_struct_cost.plugins.configurer.FrameworkPluginConfigurer;
import ru.sfera.platform.func_struct_cost.plugins.configurer.ObjectMapperPluginConfigurer;
import ru.sfera.platform.webmvc.SpringDocWebMvcConfigurer;


public class FuncStructCostPlugin extends SpringBootPlugin {

    public FuncStructCostPlugin(PluginWrapper wrapper) {
        super(wrapper, new SbpWebConfigurer(),
                new SpringDocWebMvcConfigurer(),
                new SbpDataSourceConfigurer(),
                new CalendarPluginConfigurer(),
                new ObjectMapperPluginConfigurer(),
                new AsyncPluginConfigurer(),
                new FrameworkPluginConfigurer(),
                new SbpJpaConfigurer(new String[]{"ru.sfera.platform.func_struct_cost.model.entity",
                        "ru.sfera.platform.db.models.entity"})
        );
    }


    @Override
    protected SpringBootstrap createSpringBootstrap() {
        SpringBootstrap bootstrap = new SpringBootstrap(
                FuncStructCostPlugin.this, FuncStructureCostConfiguration.class) {
        };

        bootstrap.setWebApplicationType(WebApplicationType.SERVLET);
        return bootstrap;

    }

}