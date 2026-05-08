def call(String status, String serviceName, String imageTag, String buildUrl) {
    def color = status == 'SUCCESS' ? 'good' : 'danger'
    def emoji = status == 'SUCCESS' ? ':white_check_mark:' : ':x:'
    def message = "${emoji} *${serviceName}* build ${status}\n" +
                  "Image: `${imageTag}`\n" +
                  "Build: <${buildUrl}|#${env.BUILD_NUMBER}>"

    slackSend(
        channel: '#platform-cicd',
        color: color,
        message: message
    )
}
