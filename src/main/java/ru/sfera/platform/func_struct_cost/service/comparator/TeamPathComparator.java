package ru.sfera.platform.func_struct_cost.service.comparator;

import lombok.NoArgsConstructor;

import java.util.Arrays;
import java.util.List;

@NoArgsConstructor
public class TeamPathComparator extends PathComparator {

    public static final List<String> PRIORITY = Arrays.asList("STR", "CLS", "TEM", "PSN");

    @Override
    List<String> getPriority() {
        return PRIORITY;
    }
}
