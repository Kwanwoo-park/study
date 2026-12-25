package spring.study.aws.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.InstanceProfileCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration
public class S3Config {
    @Bean(destroyMethod = "close")
    public S3Client s3Client(@Value("${cloud.aws.region.static}") String region,
                             @Value("${study.s3.instance-profile-only:${STUDY_S3_INSTANCE_PROFILE_ONLY:false}}") boolean instanceProfileOnly) {
        var builder = S3Client.builder().region(Region.of(region));
        // Local development uses the SDK's default credential chain (including AWS profiles).
        if (instanceProfileOnly) builder.credentialsProvider(InstanceProfileCredentialsProvider.create());
        return builder.build();
    }
}
