package edu.rutmiit.demo.demorest.service;

import edu.rutmiit.demo.demorest.exception.ApiException;
import edu.rutmiit.demo.way_finder_contract.dto.CityResponse;
import edu.rutmiit.demo.way_finder_contract.dto.CityRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.sql.SQLException;

@Service
public class IdempotentCityService {
    private static final String OPERATION = "create-city-v1";
    private final JdbcTemplate jdbc;
    private final CityService cities;

    public IdempotentCityService(JdbcTemplate jdbc, CityService cities) {
        this.jdbc = jdbc;
        this.cities = cities;
    }

    public record Result(CityResponse city, boolean replayed) {}
    private record Stored(String fingerprint, String state, Integer cityId, String name, String address, int timeZone, boolean expired) {}

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 3)
    public Result create(String principal, UUID key, CityRequest request) {
        if (principal == null || principal.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "В токене отсутствует идентификатор пользователя");
        }
        // Ожидание конкурирующей транзакции ограничено и не превращается в зависший запрос.
        jdbc.execute("SET LOCAL lock_timeout = '1000ms'");
        jdbc.execute("SET LOCAL statement_timeout = '2000ms'");
        CityRequest normalized = new CityRequest(request.getName().trim(), request.getAddress().trim(), request.getTimeZone());
        String fingerprint = fingerprint(normalized);
        int claimed;
        try {
            claimed = jdbc.update("""
                INSERT INTO city_idempotency(principal_id, operation, operation_key, request_fingerprint, state)
                VALUES (?, ?, ?, ?, 'IN_PROGRESS') ON CONFLICT DO NOTHING
                """, principal, OPERATION, key, fingerprint);
        } catch (DataAccessException failure) {
            // Классы-обёртки зависят от translator; PostgreSQL SQLSTATE устойчивее для этого случая.
            if (failure.getMostSpecificCause() instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                throw new ApiException(HttpStatus.CONFLICT, "Конкурирующая команда ещё выполняется; повторите тот же ключ позже");
            }
            throw failure;
        }
        if (claimed == 0) {
            // Это отдельная команда: READ COMMITTED видит уже зафиксированную запись победителя.
            Stored stored = jdbc.queryForObject("""
                    SELECT request_fingerprint, state, city_id, response_name, response_address, response_time_zone,
                           expires_at <= clock_timestamp() AS expired
                    FROM city_idempotency WHERE principal_id = ? AND operation = ? AND operation_key = ?
                    """, (row, index) -> new Stored(row.getString("request_fingerprint"), row.getString("state"),
                    row.getObject("city_id", Integer.class), row.getString("response_name"),
                    row.getString("response_address"), row.getInt("response_time_zone"), row.getBoolean("expired")),
                    principal, OPERATION, key);
            if (stored == null) { throw new IllegalStateException("Запись ключа не найдена после конфликта"); }
            if (stored.expired()) {
                throw new ApiException(HttpStatus.GONE, "Срок ключа истёк; сначала согласуйте результат операции");
            }
            if (!stored.fingerprint().equals(fingerprint)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Ключ уже использован с другими данными города");
            }
            if (!stored.state().equals("COMPLETED")) {
                throw new ApiException(HttpStatus.CONFLICT, "Команда с этим ключом ещё выполняется");
            }
            return new Result(CityResponse.builder().id(stored.cityId()).name(stored.name())
                    .address(stored.address()).timeZone(stored.timeZone()).build(), true);
        }

        // REQUIRED у CityService присоединяется к этой же локальной транзакции PostgreSQL.
        CityResponse city = cities.create(normalized);
        int completed = jdbc.update("""
                UPDATE city_idempotency SET state = 'COMPLETED', city_id = ?, response_name = ?, response_address = ?, response_time_zone = ?
                WHERE principal_id = ? AND operation = ? AND operation_key = ?
                """, city.getId(), city.getName(), city.getAddress(), city.getTimeZone(), principal, OPERATION, key);
        if (completed != 1) { throw new IllegalStateException("Не удалось сохранить результат команды"); }
        return new Result(city, false);
    }

    static String fingerprint(CityRequest request) {
        String name = request.getName();
        String address = request.getAddress();
        String canonical = name.length() + ":" + name + address.length() + ":" + address + request.getTimeZone();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JDK обязан предоставлять SHA-256", impossible);
        }
    }
}
