package ru.sfera.platform.func_struct_cost.service;

import lombok.AllArgsConstructor;
import lombok.Getter;


@Getter
@AllArgsConstructor
public enum FuncStructureCostField {

    STREAM("stream", "Стрим"),
    CLUSTER("cluster", "Кластер"),
    TEAM("team", "Команда"),

    STREAM_NUMBER("streamNumber", "Код стрима"),
    STREAM_NAME("streamName", "Название стрима"),
    CLUSTER_NUMBER("clusterNumber", "Код кластера"),
    CLUSTER_NAME("clusterName", "Название кластера"),
    TEAM_NUMBER("teamNumber", "Код команды"),
    TEAM_NAME("teamName", "Название команды"),
    PSN_NUMBER("psnNumber", "Код ПФС"),
    PSN_NAME("psnName", "Название ПФС"),
    COST("cost", "Стоимость"),
    CALC_PERIOD("calcPeriod", "Период расчета"),
    CALC_DATE("calcDate", "Дата расчета");

    private final String attribute;
    private final String title;
}
