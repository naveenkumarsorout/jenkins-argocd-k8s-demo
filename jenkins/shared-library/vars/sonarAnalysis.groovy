def call(Map config) {
    def projectKey  = config.projectKey
    def projectName = config.projectName ?: projectKey
    def sonarTokenCredId = config.sonarTokenCredId ?: 'sonarqube-token'

    withCredentials([string(credentialsId: sonarTokenCredId, variable: 'SONAR_TOKEN')]) {
        withSonarQubeEnv('sonarqube-server') {
            sh """
                mvn sonar:sonar \
                    -Dsonar.projectKey=${projectKey} \
                    -Dsonar.projectName='${projectName}' \
                    -Dsonar.host.url=${SONAR_HOST_URL} \
                    -Dsonar.token=\${SONAR_TOKEN} \
                    -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml \
                    -B -q
            """
        }
    }

    timeout(time: 5, unit: 'MINUTES') {
        waitForQualityGate abortPipeline: true
    }
}
