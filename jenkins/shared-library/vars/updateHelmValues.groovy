def call(Map config) {
    def valuesFile  = config.valuesFile
    def imageTag    = config.imageTag
    def serviceName = config.serviceName
    def branch      = config.branch ?: 'main'
    def credId      = config.credentialsId ?: 'github-credentials'

    container('yq') {
        sh "yq e '.image.tag = \"${imageTag}\"' -i ${valuesFile}"
    }

    withCredentials([usernamePassword(
        credentialsId: credId,
        usernameVariable: 'GIT_USER',
        passwordVariable: 'GIT_TOKEN'
    )]) {
        sh """
            git config user.email "jenkins-bot@demo.internal"
            git config user.name "Jenkins CI"
            git add ${valuesFile}
            git commit -m "ci(${serviceName}): update image tag to ${imageTag} [skip ci]"
            git push https://\${GIT_USER}:\${GIT_TOKEN}@github.com/naveenkumarsorout/jenkins-argocd-k8s-demo.git HEAD:${branch}
        """
    }
}
