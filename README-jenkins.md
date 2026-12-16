# Jenkins: сборка Way-finder без вебхуков

Из корня проекта в терминале IDEA (Docker Desktop должен быть запущен):

```powershell
docker compose --profile lab7-dependencies up -d --build
docker compose logs -f jenkins
```

Jenkins: http://localhost:8090 (admin / admin-dev-only). Это локальный учебный пароль; для первого запуска можно задать `$env:JENKINS_ADMIN_PASSWORD = 'свой-пароль'` перед compose up. На существующем томе пароль меняется через настройки Jenkins, а не переменной окружения. Grafana: http://localhost:3000 (admin / admin-dev-only).

В Jenkins автоматически создаётся задача Way-finder. При каждом запуске Jenkins скрипт startup.groovy загружает Jenkinsfile и ставит новую сборку в очередь. Сборка использует текущие локальные файлы проекта, включая незакоммиченные правки, без GitHub и вебхуков. Исходники монтируются только для чтения и копируются в отдельный workspace. Maven Wrapper использует версию Maven из проекта, JDK 21 предоставляется образом Jenkins. Стадии: подготовка, компиляция, тестирование и упаковка, архив JAR. Отчёты JUnit сохраняются после сборки. Testcontainers-тесты с disabledWithoutDocker=true могут пропускаться, потому что Docker socket намеренно не передаётся Jenkins.

Проверка автосборки: откройте Way-finder в Jenkins, дождитесь результата первой сборки; затем выполните в терминале:

```powershell
docker compose restart jenkins
docker compose logs -f jenkins
```

После запуска появится новая сборка с новым номером. Откройте Console Output и Stage View. Ctrl+C завершает просмотр логов, не контейнер.

Для ручной сборки используйте Build Now. Для перезапуска всего стенда можно выполнить docker compose stop, затем docker compose --profile lab7-dependencies up -d. Команда up -d без перезапуска уже работающего Jenkins новую сборку сама по себе не запускает.

Pipeline собирает все модули Maven, но не перезапускает Java-приложения, запущенные вручную на хосте. Их запуск по прежней инструкции README-lab10.md не изменён. Автоматический деплой не входит в эту реализацию. Для учебного локального стенда Jenkins выполняет сборки на встроенном executor; не открывайте этот экземпляр наружу и не запускайте непроверенные исходники.
