package ru.sfera.platform.func_struct_cost.plugins.configurer;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.laxture.sbp.spring.boot.IPluginConfigurer;
import org.laxture.sbp.spring.boot.SpringBootstrap;
import org.springframework.context.support.GenericApplicationContext;

public class ObjectMapperPluginConfigurer implements IPluginConfigurer {
    @Override
    public void onBootstrap(SpringBootstrap bootstrap, GenericApplicationContext pluginApplicationContext) {
        bootstrap.importBeanFromMainContext(pluginApplicationContext, ObjectMapper.class);
    }
}
