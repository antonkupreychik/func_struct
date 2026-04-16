package ru.sfera.platform.func_struct_cost.config;

import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.time.LocalDate;

@Component
public class DatesKeyGenerator implements KeyGenerator {
    @Override
    public Object generate(Object target, Method method, Object... params) {
        LocalDate from = (LocalDate) params[0];
        LocalDate to = (LocalDate) params[1];
        return from.toString() + "_" + to.toString();
    }
}
