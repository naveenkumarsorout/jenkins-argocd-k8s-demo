def call(Map config) {
    def imageName   = config.imageName
    def imageTag    = config.imageTag
    def contextPath = config.contextPath ?: '.'
    def credId      = config.credentialsId ?: 'dockerhub-credentials'

    container('docker') {
        dir(contextPath) {
            withCredentials([usernamePassword(
                credentialsId: credId,
                usernameVariable: 'DOCKER_USER',
                passwordVariable: 'DOCKER_PASS'
            )]) {
                sh """
                    echo \$DOCKER_PASS | docker login docker.io -u \$DOCKER_USER --password-stdin
                    docker build \
                        --label "git.commit=${imageTag}" \
                        --label "build.number=${env.BUILD_NUMBER}" \
                        -t ${imageName}:${imageTag} \
                        -t ${imageName}:latest \
                        .
                    docker push ${imageName}:${imageTag}
                    docker push ${imageName}:latest
                    docker rmi ${imageName}:${imageTag} ${imageName}:latest || true
                """
            }
        }
    }
}
