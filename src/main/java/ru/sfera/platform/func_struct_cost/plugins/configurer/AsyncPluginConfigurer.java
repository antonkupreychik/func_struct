package ru.sfera.platform.func_struct_cost.plugins.configurer;

import org.laxture.sbp.spring.boot.IPluginConfigurer;
import org.laxture.sbp.spring.boot.SpringBootstrap;
import org.springframework.context.support.GenericApplicationContext;

public class AsyncPluginConfigurer implements IPluginConfigurer {

    @Override
    public void onBootstrap(SpringBootstrap bootstrap, GenericApplicationContext pluginApplicationContext) {
        bootstrap.importBeanFromMainContext(pluginApplicationContext, "asyncTaskExecutor");
        bootstrap.importBeanFromMainContext(pluginApplicationContext, "delegatingSecurityAsyncTaskExecutor");
    }
}
