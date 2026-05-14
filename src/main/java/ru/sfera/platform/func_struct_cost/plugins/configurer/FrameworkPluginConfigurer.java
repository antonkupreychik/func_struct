package ru.sfera.platform.func_struct_cost.plugins.configurer;


import lombok.SneakyThrows;
import org.laxture.sbp.spring.boot.IPluginConfigurer;
import org.laxture.sbp.spring.boot.SpringBootstrap;
import org.springframework.cache.CacheManager;
import org.springframework.context.support.GenericApplicationContext;
import ru.sfera.platform.core.api.domains.DomainContextAware;
import ru.sfera.platform.core.api.entity.service.PublicEntityService;
import ru.sfera.platform.repositories.UserRepository;
import ru.sfera.platform.repositories.entity.EntityRepository;
import ru.sfera.platform.team.api.common.service.CatalogService;
import ru.sfera.platform.team.api.common.utils.RelationPropertiesConverter;

public class FrameworkPluginConfigurer implements IPluginConfigurer {
    @SneakyThrows
    @Override
    public void onBootstrap(SpringBootstrap bootstrap, GenericApplicationContext pluginApplicationContext) {
        bootstrap.importBeanFromMainContext(pluginApplicationContext, PublicEntityService.class);
        bootstrap.importBeanFromMainContext(pluginApplicationContext, CatalogService.class);
        bootstrap.importBeanFromMainContext(pluginApplicationContext, CacheManager.class);
        bootstrap.importBeanFromMainContext(pluginApplicationContext, RelationPropertiesConverter.class);
        // RateHistoryRepository больше не импортируется из main context —
        // плагин ходит в teams.rate_change_history через собственный
        // RateChangeHistoryRepository (см. ТЗ POST 3.4.1).
        bootstrap.importBeanFromMainContext(pluginApplicationContext, DomainContextAware.class);
        bootstrap.importBeanFromMainContext(pluginApplicationContext, EntityRepository.class);
        bootstrap.importBeanFromMainContext(pluginApplicationContext, UserRepository.class);
    }

}
