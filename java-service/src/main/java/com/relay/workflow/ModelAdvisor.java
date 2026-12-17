package com.relay.workflow;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Typed Spring AI output remains untrusted. No tools or credentials are exposed to the model. */
@Component
public class ModelAdvisor {
    public record Advice(List<String> risks,List<String> questions,List<String> recommendations) {}
    private final ObjectProvider<ChatClient.Builder> builders;
    private final String provider;
    public ModelAdvisor(ObjectProvider<ChatClient.Builder> builders,@Value("${spring.ai.model.chat:none}") String provider){this.builders=builders;this.provider=provider;}
    public Map<String,Object> review(String role,String context){
        if("none".equalsIgnoreCase(provider)) return Map.of("mode","offline","note","Spring AI disabled; deterministic capability retained");
        ExecutorService executor=Executors.newVirtualThreadPerTaskExecutor();
        try {
            ChatClient.Builder builder=builders.getIfAvailable();
            if(builder==null) return Map.of("mode","fallback","note","Model unavailable; reviewed capability retained");
            Future<Advice> future=executor.submit(()->builder.build().prompt()
                    .system("You are a "+role+" engineering reviewer. Return only typed risks, questions, recommendations. Do not output commands, code, secrets, or approval decisions.")
                    .user(context).call().entity(Advice.class));
            Advice advice=future.get(15,TimeUnit.SECONDS);
            if(advice==null||!valid(advice.risks())||!valid(advice.questions())||!valid(advice.recommendations())) throw new IllegalArgumentException("Invalid response");
            return Map.of("mode","spring-ai","risks",advice.risks(),"questions",advice.questions(),"recommendations",advice.recommendations());
        } catch(Exception ex){
            if(ex instanceof InterruptedException) Thread.currentThread().interrupt();
            return Map.of("mode","fallback","note","Model unavailable or response invalid; reviewed capability retained");
        } finally {executor.shutdownNow();}
    }
    private static boolean valid(List<String> xs){return xs!=null&&xs.size()<=8&&xs.stream().allMatch(x->x!=null&&x.length()<=300);}
}
