package ru.sfera.platform.func_struct_cost.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import ru.sfera.platform.func_struct_cost.config.FuncStructureCostCalendarServiceConfig;
import ru.sfera.platform.team.api.finances.model.dto.CalendarResponse;
import ru.sfera.platform.team.api.finances.model.dto.Day;
import ru.sfera.platform.team.api.finances.model.dto.DetailedCalendarResponse;
import ru.sfera.platform.team.api.finances.model.dto.Month;
import ru.sfera.platform.team.api.finances.model.dto.Statistics;
import ru.sfera.platform.team.common.auth.service.CommonTokenService;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;


@Service
public class FuncStructureCostCalendarService {

    public static final DateTimeFormatter DATE_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final String DETAILED = "/detailed";
    private final String PATH_PERIOD = "/period";
    private final String WEEK_TYPE = "week_type";
    private final String START_DATE = "start_date";
    private final String END_DATE = "end_date";
    private final int FIVE_DAY_WORK_WEEK = 0;

    private final CommonTokenService tokenService;
    private final FuncStructureCostCalendarServiceConfig calendarServiceConfig;
    private final RestTemplate calendarRestTemplate;

    public FuncStructureCostCalendarService(@Qualifier("calendarRestTemplate") RestTemplate calendarRestTemplate,
                                            @Qualifier("calendarTokenService") CommonTokenService tokenService,
                                            FuncStructureCostCalendarServiceConfig calendarServiceConfig) {
        this.tokenService = tokenService;
        this.calendarRestTemplate = calendarRestTemplate;
        this.calendarServiceConfig = calendarServiceConfig;
    }

    @Retryable(
            maxAttemptsExpression = "${sfera.calendar.max-attempts}",
            backoff = @Backoff(maxDelayExpression = "${sfera.calendar.max-delay}"))
    @Cacheable(
            value = "work_days",
            keyGenerator = "datesKeyGenerator",
            unless = "#result==null")
    public int getWorkDays(LocalDate from, LocalDate to) {
        HttpEntity<String> calendar = tokenService.httpEntityWithRequiredHeaders();
        UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder
                .fromUriString(calendarServiceConfig.getUrl() + calendarServiceConfig.getCalendarEndpoint() + PATH_PERIOD)
                .queryParam(START_DATE, from.format(DATE_TIME_FORMATTER))
                .queryParam(END_DATE, to.format(DATE_TIME_FORMATTER))
                .queryParam(WEEK_TYPE, FIVE_DAY_WORK_WEEK);
        String url = uriComponentsBuilder.build().toString();
        ResponseEntity<CalendarResponse> response = calendarRestTemplate.exchange(url, HttpMethod.GET, calendar, CalendarResponse.class);
        Statistics statistics = Objects.requireNonNull(response.getBody()).getStatistics();
        return statistics.getWorkDays();
    }

    @Retryable(
            maxAttemptsExpression = "${sfera.calendar.max-attempts}",
            backoff = @Backoff(maxDelayExpression = "${sfera.calendar.max-delay}"))
    @Cacheable(value = "non_working_days", keyGenerator = "datesKeyGenerator")
    public List<Month> getNonWorkingDays(LocalDate from, LocalDate to) {
        if (from.equals(to)) {
            return getWorkDay(from);
        }
        DetailedCalendarResponse response = fetchCalendarData(from, to,
                calendarServiceConfig.getUrl() + calendarServiceConfig.getCalendarEndpoint() + PATH_PERIOD + DETAILED
        );
        return response.getMonths();
    }

    private List<Month> getWorkDay(LocalDate date) {
        DetailedCalendarResponse response = fetchCalendarData(date.minusDays(1), date,
                calendarServiceConfig.getUrl() + calendarServiceConfig.getCalendarEndpoint() +
                        PATH_PERIOD + DETAILED
        );
        return response.getMonths().stream()
                .filter(month -> month.getMonth() == date.getMonthValue())
                .peek(month -> {
                    List<Day> concreteDay = month.getDays().stream()
                            .filter(day -> day.getDate().equals(date))
                            .toList();
                    month.setDays(concreteDay);
                })
                .filter(month -> !month.getDays().isEmpty())
                .toList();
    }

    private DetailedCalendarResponse fetchCalendarData(LocalDate from, LocalDate to, String uriString) {
        HttpEntity<String> calendar = tokenService.httpEntityWithRequiredHeaders();
        UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder
                .fromUriString(uriString)
                .queryParam(START_DATE, from.format(DATE_TIME_FORMATTER))
                .queryParam(END_DATE, to.format(DATE_TIME_FORMATTER))
                .queryParam(WEEK_TYPE, FIVE_DAY_WORK_WEEK);
        String url = uriComponentsBuilder.build().toString();
        ResponseEntity<DetailedCalendarResponse> response = calendarRestTemplate.exchange(url, HttpMethod.GET, calendar, DetailedCalendarResponse.class);
        return Objects.requireNonNull(response.getBody());
    }


}
