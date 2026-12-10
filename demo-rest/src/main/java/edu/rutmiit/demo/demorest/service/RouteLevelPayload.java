package edu.rutmiit.demo.demorest.service;

// Внутренняя аналитика возвращает только результат расчёта.
record RouteLevelPayload(Long routeId, Integer level, String typeDistance) {
    RouteLevelPayload {
        if (routeId == null || level == null || level < 1 || level > 10 || typeDistance == null) {
            throw new IllegalArgumentException("Некорректный ответ сервиса аналитики");
        }
    }
}
