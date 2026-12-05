package io.casehub.ops.service.goal;

import io.casehub.desiredstate.goal.adapter.GoalGraphCompiler;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class GoalCompilationProducer {

    @Produces
    @ApplicationScoped
    public GoalGraphCompiler goalGraphCompiler() {
        return new GoalGraphCompiler();
    }
}
