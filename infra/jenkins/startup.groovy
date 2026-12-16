import jenkins.model.Jenkins
import hudson.security.HudsonPrivateSecurityRealm
import hudson.security.FullControlOnceLoggedInAuthorizationStrategy
import hudson.model.Cause
import org.jenkinsci.plugins.workflow.job.WorkflowJob
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition

// Local educational Jenkins: configure authentication on first boot only.
def jenkins = Jenkins.get()
if (!(jenkins.securityRealm instanceof HudsonPrivateSecurityRealm)) {
    def realm = new HudsonPrivateSecurityRealm(false)
    realm.createAccount('admin', System.getenv('JENKINS_ADMIN_PASSWORD'))
    jenkins.setSecurityRealm(realm)
    def strategy = new FullControlOnceLoggedInAuthorizationStrategy()
    strategy.setAllowAnonymousRead(false)
    jenkins.setAuthorizationStrategy(strategy)
}
jenkins.setNumExecutors(1)
jenkins.save()

// Reload Pipeline as code from the mounted project on every Jenkins startup.
def job = jenkins.getItem('Way-finder')
if (job == null) {
    job = jenkins.createProject(WorkflowJob, 'Way-finder')
}
job.setDefinition(new CpsFlowDefinition(new File('/project/Jenkinsfile').getText('UTF-8'), true))
job.setDescription('Rebuilds the local Way-finder project automatically on Jenkins startup. No webhooks.')
job.save()
def buildFuture = job.scheduleBuild2(
        0,
        new hudson.model.CauseAction(new Cause.LegacyCodeCause())
)

if (buildFuture != null) {
    println('[Way-finder] Startup build successfully queued')
} else {
    println('[Way-finder] ERROR: Could not schedule startup build')
}