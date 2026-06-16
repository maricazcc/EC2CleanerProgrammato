package cleaner;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class EC2Cleaner implements RequestHandler<Object, String> {

    private final Ec2Client ec2 = Ec2Client.create();
    private final S3Client s3 = S3Client.create();

    private static final int HOURS_THRESHOLD = 4;
    private static final String BUCKET_NAME = "academy-s3-demo-zocco"; // opzionale

    @Override
    public String handleRequest(Object input, Context context) {

        List<String> stoppedInstances = new ArrayList<>();

        context.getLogger().log("Avvio EC2Cleaner...\n");

        DescribeInstancesResponse response = ec2.describeInstances();

        for (Reservation reservation : response.reservations()) {
            for (Instance instance : reservation.instances()) {

                if (instance.state().name() != InstanceStateName.RUNNING) {
                    continue;
                }

                String instanceId = instance.instanceId();

                // Controllo tag AutoStop=true
                boolean autoStop = instance.tags().stream()
                        .anyMatch(tag -> tag.key().equals("AutoStop")
                                && tag.value().equalsIgnoreCase("true"));

                if (!autoStop) {
                    continue;
                }

                // Calcolo durata
                Instant launchTime = instance.launchTime();
                long hoursRunning = Duration.between(launchTime, Instant.now()).toHours();

                context.getLogger().log("Istanza: " + instanceId +
                        " attiva da " + hoursRunning + " ore\n");

                // Condizione
                if (hoursRunning > HOURS_THRESHOLD) {
                    stopInstance(instanceId, context);
                    stoppedInstances.add(instanceId);
                }
            }
        }

        // Report su S3 (opzionale)
        if (!stoppedInstances.isEmpty()) {
            uploadReport(stoppedInstances, context);
        }

        String msg = "Istanze fermate: " + stoppedInstances.size();
        context.getLogger().log(msg);

        return msg;
    }

    private void stopInstance(String instanceId, Context context) {

        ec2.stopInstances(StopInstancesRequest.builder()
                .instanceIds(instanceId)
                .build());

        context.getLogger().log("STOP eseguito su: " + instanceId + "\n");
    }

    private void uploadReport(List<String> instances, Context context) {

        try {
            String content = "Istanze fermate:\n" + String.join("\n", instances);

            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(BUCKET_NAME)
                    .key("report-" + System.currentTimeMillis() + ".txt")
                    .build();

            s3.putObject(request,
                    software.amazon.awssdk.core.sync.RequestBody.fromString(content));

            context.getLogger().log("Report salvato su S3\n");

        } catch (Exception e) {
            context.getLogger().log("Errore S3: " + e.getMessage() + "\n");
        }
    }
}
