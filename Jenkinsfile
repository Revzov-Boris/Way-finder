pipeline {
    agent any
    options {
        disableConcurrentBuilds()
        disableResume()
        skipDefaultCheckout()
        buildDiscarder(logRotator(numToKeepStr: '10'))
        timeout(time: 45, unit: 'MINUTES')
    }
    stages {
        stage('Prepare sources') {
            steps {
                deleteDir()
                sh '''
                    tar -C /project --exclude=.git --exclude=.idea --exclude=target --exclude=runtime-logs -cf /tmp/way-finder-${BUILD_NUMBER}.tar .
                    tar -xf /tmp/way-finder-${BUILD_NUMBER}.tar
                    rm /tmp/way-finder-${BUILD_NUMBER}.tar
                    sed -i 's/\\r$//' mvnw
                    chmod +x mvnw
                    docker info --format '{{.ServerVersion}}'
                    docker compose version
                    java -version
                    ./mvnw -version
                '''
            }
        }
        stage('Compile') {
            steps { sh './mvnw -B -ntp clean compile' }
        }
        stage('Test and package') {
            steps { sh './mvnw -B -ntp verify' }
        }
        stage('Build Docker images') {
            steps {
                sh 'docker compose --profile deploy build demo-rest analytic-rest audit-service gateway-service notification-service grpc-analytics-server grpc-enrichment-client'
            }
        }
        stage('Deploy microservices') {
            steps {
                sh '''
                    curl --fail --retry 30 --retry-delay 2 --retry-all-errors http://keycloak:8080/realms/way-finder/.well-known/openid-configuration >/dev/null
                    docker compose --profile deploy up -d --no-deps --force-recreate --no-build --wait --wait-timeout 240 demo-rest analytic-rest audit-service gateway-service notification-service grpc-analytics-server grpc-enrichment-client
                    docker compose --profile deploy ps
                '''
            }
        }
        stage('Archive JARs') {
            steps {
                archiveArtifacts artifacts: '*/target/*.jar', fingerprint: true
            }
        }
    }
    post {
        always {
            junit testResults: '**/target/surefire-reports/TEST-*.xml,**/target/failsafe-reports/TEST-*.xml', allowEmptyResults: true
        }
    }
}
