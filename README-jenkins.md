# Jenkins и Grafana — автоматическая сборка и деплой

Из корня проекта в PowerShell при запущенном Docker Desktop:

```powershell
docker compose up -d --build
docker compose logs -f jenkins
```

Jenkins автоматически ставит задачу Way-finder в очередь при каждом старте. Откройте http://localhost:8090 (admin / admin-dev-only) и выберите Way-finder. Grafana доступна по http://localhost:3000 (admin / admin-dev-only).

Pipeline копирует локальные исходники, компилирует, запускает Maven verify (включая интеграционные тесты через Testcontainers), собирает семь Docker-образов, пересоздаёт микросервисы и ждёт успешных проверок здоровья. Архивирует JAR и публикует результаты JUnit. Если тесты не проходят, деплой не запускается. Вебхуки не используются.

Для повторной автоматической сборки:

```powershell
docker compose restart jenkins
docker compose logs -f jenkins
```

После SUCCESS проверьте контейнеры:

```powershell
docker compose --profile deploy ps
Invoke-RestMethod http://localhost:9088/actuator/health
Invoke-RestMethod http://localhost:9080/actuator/health
Invoke-RestMethod http://localhost:9083/actuator/health
Invoke-RestMethod http://localhost:9081/actuator/health
```

Сервисы: demo-rest (8080), audit-service (8081), grpc-enrichment-client (8082), analytic-rest (8083), notification-service (8084), grpc-analytics-server (HTTP 8086, gRPC 9090), gateway-service (8088). Модули контрактов включаются в JAR приложений. Prometheus: http://localhost:19090/targets.

Перед запуском остановите приложения, ранее запущенные вручную в IDE, чтобы освободить порты. Jenkins использует Docker socket для тестов и деплоя, поэтому стенд предназначен для локальной разработки с доверенными исходниками.

Для полного выключения без удаления данных:

```powershell
docker compose --profile deploy stop
```

При следующем docker compose up -d Jenkins снова запустит pipeline. Build Now позволяет запустить задачу вручную.
