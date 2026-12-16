pipeline {
    agent any
    options {
        disableConcurrentBuilds()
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
