package com.relay.workflow;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.nio.file.*;
import java.util.*;

@Component
@ConditionalOnProperty(name="relay.command")
public class WorkflowCli implements ApplicationRunner {
    private final WorkflowEngine engine;private final ObjectMapper mapper;
    public WorkflowCli(WorkflowEngine engine,ObjectMapper mapper){this.engine=engine;this.mapper=mapper;}
    private String arg(ApplicationArguments a,String name,String fallback){var list=a.getOptionValues("relay."+name);return list==null||list.isEmpty()?fallback:list.getFirst();}
    @Override public void run(ApplicationArguments a)throws Exception{
        String cmd=arg(a,"command","status");Path run=Path.of(arg(a,"run","runs/java")).toAbsolutePath();String actor=arg(a,"actor",null);
        if(cmd.equals("demo")){
            List<Map<String,Object>> summaries=new ArrayList<>();List<Long> recovery=new ArrayList<>();
            List<String[]> cases=List.of(new String[]{"greenfield","greenfield",null},new String[]{"brownfield","brownfield","retry-tests"},new String[]{"ambiguous","ambiguous",null},new String[]{"test-failure","brownfield","fail-tests"},new String[]{"release-failure","brownfield","release"});
            for(var c:cases){
                Path path=run.resolve(c[0]);engine.start(path,c[1],c[2]);RunState s=engine.advance(path);
                if(s.status.equals("waiting_clarification")){engine.clarify(path,"SIMULATED-DEMO-REVIEWER","explicit-ttl-404");engine.advance(path);}
                s=engine.status(path);if(!"waiting_approval".equals(s.status))throw new IllegalStateException("Before change gate: "+c[0]+" "+s.status+" "+s.audit.getLast());
                engine.approve(path,"change_approval","SIMULATED-DEMO-REVIEWER");s=engine.advance(path);
                if(s.status.equals("waiting_approval")){engine.approve(path,"release_approval","SIMULATED-DEMO-REVIEWER");s=engine.advance(path);}
                String expected=c[0].endsWith("failure")?"failed":"released";
                if(!expected.equals(s.status))throw new IllegalStateException("Unexpected demo outcome: "+c[0]+" "+s.status);
                var summary=new LinkedHashMap<>(engine.summary(s));summary.put("label",c[0]);summaries.add(summary);recovery.addAll(s.recoveryMillis);
            }
            var metrics=Map.of("successRate",summaries.stream().filter(s->s.get("status").equals("released")).count()/(double)summaries.size(),
                    "retryRunRate",summaries.stream().filter(s->(int)s.get("retries")>0).count()/(double)summaries.size(),
                    "rollbackRunRate",summaries.stream().filter(s->(int)s.get("rollbacks")>0).count()/(double)summaries.size(),
                    "meanRecoveryMillis",recovery.stream().mapToLong(Long::longValue).average().orElse(0),
                    "meanEndToEndMillis",summaries.stream().mapToLong(s->(long)s.get("latencyMillis")).average().orElse(0));
            var report=Map.of("note","Synthetic demo; reviewer approvals are simulated; not production SLOs","runs",summaries,"metrics",metrics);
            mapper.writerWithDefaultPrettyPrinter().writeValue(run.resolve("report.json").toFile(),report);System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));return;
        }
        RunState state=switch(cmd){
            case "start"->engine.start(run,arg(a,"scenario","greenfield"),arg(a,"fault",null));
            case "advance"->engine.advance(run);
            case "approve"->engine.approve(run,arg(a,"gate",""),actor);
            case "clarify"->engine.clarify(run,actor,arg(a,"choice",""));
            case "stop"->engine.stop(run,actor);
            case "status"->engine.status(run);
            default->throw new IllegalArgumentException("Unknown command "+cmd);
        };
        System.out.println(mapper.writerWithDefaultPrettyPrinter().writeValueAsString(engine.summary(state)));
        if(state.status.equals("waiting_clarification"))System.out.println(state.outputs.get("requirements").get("needsInput"));
    }
}
