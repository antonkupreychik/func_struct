package ru.sfera.platform.func_struct_cost.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CALC_DATE;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CALC_PERIOD;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CLUSTER;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CLUSTER_NAME;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.CLUSTER_NUMBER;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.COST;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.PSN_NAME;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.PSN_NUMBER;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.STREAM;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.STREAM_NAME;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.STREAM_NUMBER;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.TEAM;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.TEAM_NAME;
import static ru.sfera.platform.func_struct_cost.service.FuncStructureCostField.TEAM_NUMBER;


@Service
public class PluginFuncStructureCostFieldsService {

    public static final String ATTRS_NAME = "attributeName";
    public static final String FUNC_STRUCT_NAME = "funcName";
    public static final String ATTRS_NUMBER = "attributeNumber";

    public static final Map<String, Map<String, Supplier<String>>> FUNC_STRUCT_ATTRIBUTE =
            Map.of(
                    "STR",
                    Map.of(
                            ATTRS_NAME, STREAM_NAME::getAttribute,
                            ATTRS_NUMBER, STREAM_NUMBER::getAttribute,
                            FUNC_STRUCT_NAME, STREAM::getTitle
                    ),
                    "CLS",
                    Map.of(
                            ATTRS_NAME, CLUSTER_NAME::getAttribute,
                            ATTRS_NUMBER, CLUSTER_NUMBER::getAttribute,
                            FUNC_STRUCT_NAME, CLUSTER::getTitle
                    ),
                    "TEM",
                    Map.of(
                            ATTRS_NAME, TEAM_NAME::getAttribute,
                            ATTRS_NUMBER, TEAM_NUMBER::getAttribute,
                            FUNC_STRUCT_NAME, TEAM::getTitle
                    ),
                    "PSN",
                    Map.of(
                            ATTRS_NAME, PSN_NAME::getAttribute,
                            ATTRS_NUMBER, PSN_NUMBER::getAttribute
                    )
            );

    private final List<FuncStructureCostField> fields =
        List.of(
            STREAM_NUMBER, STREAM_NAME,
            CLUSTER_NUMBER, CLUSTER_NAME,
            TEAM_NUMBER, TEAM_NAME,
            PSN_NUMBER, PSN_NAME,
            COST,
            CALC_PERIOD,
            CALC_DATE
        );


    public List<String> titles(List<String> attributes) {
        return getFieldOrTitleList(attributes, FuncStructureCostField::getTitle);
    }


    public List<String> fields(List<String> attributes) {
        return getFieldOrTitleList(attributes, FuncStructureCostField::getAttribute);
    }

    private <T> List<T> getFilteredExportData(List<String> attributes, Function<FuncStructureCostField, T> mapper) {
        return fields.stream()
            .filter(attrs -> attributes.stream()
                .anyMatch(attr -> attr.equalsIgnoreCase(attrs.getAttribute())))
            .map(mapper)
            .toList();
    }

    private <T> List<T> getFieldOrTitleList(List<String> attributes, Function<FuncStructureCostField, T> mapper) {
        return attributes.stream()
            .filter(funcCost ->
                funcCost.equalsIgnoreCase(PSN_NUMBER.getAttribute()) && funcCost.equalsIgnoreCase(PSN_NAME.getAttribute())
            )
            .findFirst()
            .map(func -> getFilteredExportData(attributes, mapper))
            .orElseGet(
                () -> {
                    var localList = new ArrayList<>(attributes);
                    localList.add(PSN_NUMBER.getAttribute());
                    localList.add(PSN_NAME.getAttribute());
                    return getFilteredExportData(localList, mapper);
                }
            );
    }

}
