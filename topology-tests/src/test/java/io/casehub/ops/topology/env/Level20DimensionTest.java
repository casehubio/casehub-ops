package io.casehub.ops.topology.env;

import io.casehub.ops.api.deployment.ApplicationDeploymentTarget;
import io.casehub.ops.testing.dimension.ContainerSpec;
import io.casehub.ops.testing.dimension.DeployDimension;
import io.casehub.ops.testing.dimension.DimensionTest;
import io.casehub.ops.testing.dimension.DriftReconciliationDimension;
import io.casehub.ops.testing.dimension.FleetDimension;
import io.casehub.ops.testing.env.TargetEnvironment;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestTemplate;

import java.util.Map;

@DimensionTest(
        containers = {
                @ContainerSpec(
                        name = "coordinator",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=coordinator"}),
                @ContainerSpec(
                        name = "worker-1",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=worker"}),
                @ContainerSpec(
                        name = "worker-2",
                        image = "localhost/casehubio/casehub-runtime:latest",
                        env = {"role=worker"})
        },
        dimensions = {DeployDimension.class, FleetDimension.class,
                DriftReconciliationDimension.class}
)
@Tag("integration-live")
class Level20DimensionTest {

    static ApplicationDeploymentTarget createTarget() {
        return TargetEnvironmentFactory.createTarget(
                TargetEnvironment.current(), Map.of());
    }

    @TestTemplate
    void dimension() {}
}
