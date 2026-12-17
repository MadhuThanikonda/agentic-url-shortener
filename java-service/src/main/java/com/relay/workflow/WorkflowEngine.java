package com.relay.workflow;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class WorkflowEngine {
    static final String POLICY="src/main/java/com/relay/link/ExpiryPolicy.java";
    static final String TEMPLATE="templates/v1/ExpiryPolicy.java";
    public static final Map<String,List<String>> GRAPH;
    static {
        Map<String,List<String>> g=new LinkedHashMap<>();
        g.put("requirements",List.of());g.put("plan",List.of("requirements"));g.put("design",List.of("plan"));
        g.put("change_approval",List.of("design"));g.put("implementation",List.of("change_approval"));
        g.put("tests",List.of("implementation"));g.put("security",List.of("implementation"));g.put("documentation",List.of("implementation"));
        g.put("release_approval",List.of("tests","security","documentation"));g.put("release",List.of("release_approval"));
        GRAPH=Collections.unmodifiableMap(g);
    }
    private static final Set<String> GATES=Set.of("change_approval","release_approval");
    private static final Set<String> TERMINAL=Set.of("released","failed","stopped");
    private final ObjectMapper json;
    private final ModelAdvisor advisor;
    private final Path workspace;
    private final String maven;
    public WorkflowEngine(ObjectMapper mapper,ModelAdvisor advisor,@Value("${relay.workspace}")String workspace,@Value("${relay.maven}")String maven){
        this.json=mapper.copy().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);this.advisor=advisor;this.workspace=Path.of(workspace).toAbsolutePath().normalize();this.maven=maven;
    }
    private Path stateFile(Path run){return run.resolve("state.json");}
    private void write(Path p,Object data) throws IOException{
        Path temp=p.resolveSibling(p.getFileName()+".tmp");
        json.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(),data);
        Files.move(temp,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    private String sha(byte[] data){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}catch(Exception e){throw new IllegalStateException(e);}}
    private String hash(Object data){try{return sha(json.writeValueAsBytes(data));}catch(Exception e){throw new IllegalStateException(e);}}
    private void event(RunState s,String type,Map<String,?> fields){
        Map<String,Object> e=new LinkedHashMap<>(fields);e.put("type",type);e.put("revision",s.revision);e.put("seq",s.audit.size()+1);e.put("millis",System.currentTimeMillis());
        e.put("previous",s.audit.isEmpty()?"GENESIS":s.audit.getLast().get("hash"));e.put("hash",hash(e));s.audit.add(e);
    }
    public boolean verifyAudit(RunState s){
        String prev="GENESIS";
        for(int i=0;i<s.audit.size();i++){
            var copy=new LinkedHashMap<>(s.audit.get(i));Object expected=copy.remove("hash");
            if(!Objects.equals(copy.get("previous"),prev)||!Objects.equals(copy.get("seq"),i+1)||!Objects.equals(hash(copy),expected))return false;
            prev=String.valueOf(expected);
        }return true;
    }
    private RunState load(Path run)throws IOException{RunState s=json.readValue(stateFile(run).toFile(),RunState.class);if(!verifyAudit(s))throw new IllegalArgumentException("Audit chain invalid");return s;}
    private void save(Path run,RunState s)throws IOException{write(stateFile(run),s);}
    private void reset(RunState s){s.nodes.clear();GRAPH.keySet().forEach(n->s.nodes.put(n,"pending"));s.outputs.clear();s.status="active";}
    @FunctionalInterface interface Work {RunState apply()throws Exception;}
    private synchronized RunState locked(Path run,Work work)throws Exception{
        Files.createDirectories(run);
        try(var channel=FileChannel.open(run.resolve(".lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=channel.lock()){return work.apply();}
    }
    public RunState start(Path run,String scenario,String fault)throws Exception{return locked(run,()->{
        if(Files.exists(stateFile(run)))throw new IllegalArgumentException("Run already exists");
        if(!Set.of("greenfield","brownfield","ambiguous").contains(scenario))throw new IllegalArgumentException("Unknown scenario");
        if(fault!=null&&!Set.of("retry-tests","fail-tests","release").contains(fault))throw new IllegalArgumentException("Unknown fault");
        RunState s=new RunState();s.scenario=scenario;s.fault=fault;reset(s);event(s,"run_created",Map.of("scenario",scenario,"graph",GRAPH));save(run,s);return s;
    });}
    public RunState clarify(Path run,String actor,String choice)throws Exception{return locked(run,()->{
        RunState s=load(run);if(!s.scenario.equals("ambiguous")||TERMINAL.contains(s.status)||!choice.equals("explicit-ttl-404"))throw new IllegalArgumentException("Unsupported clarification");
        requireActor(actor);s.clarification="Optional TTL, 1–31536000 seconds; expired links return 404 without a click";
        event(s,"replan",Map.of("actor",actor,"choice",choice,"previousOutputs",hash(s.outputs)));
        s.revision++;reset(s);save(run,s);return s;
    });}
    private static void requireActor(String actor){if(actor==null||actor.isBlank())throw new IllegalArgumentException("Reviewer actor required");}
    private Map<String,String> inputs(RunState s,String node){return GRAPH.get(node).stream().collect(Collectors.toMap(d->d,d->hash(s.outputs.get(d)),(a,b)->a,TreeMap::new));}
    public RunState approve(Path run,String gate,String actor)throws Exception{return locked(run,()->{
        RunState s=load(run);requireActor(actor);
        if(!GATES.contains(gate)||!"waiting".equals(s.nodes.get(gate))||TERMINAL.contains(s.status))throw new IllegalArgumentException("Gate is not awaiting approval");
        Map<String,Object> out=new LinkedHashMap<>();out.put("actor",actor);out.put("revision",s.revision);out.put("inputs",inputs(s,gate));
        if(gate.equals("release_approval"))out.put("manifest",manifest(run.resolve("candidate")));
        s.outputs.put(gate,out);s.nodes.put(gate,"done");s.status="active";event(s,"approval",Map.of("gate",gate,"decision",out));save(run,s);return s;
    });}
    public RunState stop(Path run,String actor)throws Exception{return locked(run,()->{
        RunState s=load(run);requireActor(actor);if(TERMINAL.contains(s.status))throw new IllegalArgumentException("Already terminal");
        terminal(s,"stopped");event(s,"safe_stop",Map.of("actor",actor));save(run,s);return s;
    });}
    private void terminal(RunState s,String status){s.status=status;s.finished=System.currentTimeMillis();}
    private Map<String,String> manifest(Path dir)throws IOException{
        Map<String,String> map=new TreeMap<>();if(!Files.exists(dir))return map;
        try(var paths=Files.walk(dir)){for(Path p:paths.filter(Files::isRegularFile).toList()){
            String name=dir.relativize(p).toString().replace('\\','/');if(name.startsWith("target/"))continue;
            if(Files.isSymbolicLink(p))throw new IOException("Symlink rejected");map.put(name,sha(Files.readAllBytes(p)));
        }}return map;
    }
    private static void erase(Path dir)throws IOException{if(Files.exists(dir))try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
    private void copy(Path source,Path dest)throws IOException{
        Files.createDirectories(dest);try(var paths=Files.walk(source)){for(Path p:paths.toList()){
            Path rel=source.relativize(p);if(rel.toString().equals("target")||rel.startsWith("target"))continue;
            if(Files.isSymbolicLink(p))throw new IOException("Symlink rejected");
            Path to=dest.resolve(rel);if(Files.isDirectory(p))Files.createDirectories(to);else {Files.createDirectories(to.getParent());Files.copy(p,to,StandardCopyOption.REPLACE_EXISTING);}
        }}
    }
    private void stage(Path dest,boolean v1)throws IOException{
        erase(dest);Files.createDirectories(dest);Files.copy(workspace.resolve("pom.xml"),dest.resolve("pom.xml"));
        copy(workspace.resolve("src"),dest.resolve("src"));
        if(v1)Files.copy(workspace.resolve(TEMPLATE),dest.resolve(POLICY),StandardCopyOption.REPLACE_EXISTING);
    }
    private Map<String,Object> agent(Path run,RunState s,String n)throws Exception{
        Path candidate=run.resolve("candidate");
        return switch(n){
            case "requirements"->{
                if(s.scenario.equals("ambiguous")&&s.clarification==null)yield Map.of("needsInput","Should links expire by explicit TTL, and what response should expired links return?");
                String intent=s.scenario.equals("greenfield")?"Create short links with atomic redirect analytics":"Enhance existing links with optional expiration";
                yield Map.of("intent",intent,"acceptance",s.scenario.equals("greenfield")?List.of("HTTP(S) destination","authenticated management","atomic click counts"):List.of("existing links stay valid","TTL 1–31536000 seconds","expired links return 404"),"clarification",s.clarification==null?"N/A":s.clarification,"model",advisor.review("requirements",intent));
            }
            case "plan"->Map.of("target",s.scenario.equals("greenfield")?"v1":"v2","dependencies",GRAPH,"model",advisor.review("planning",s.outputs.get("requirements").toString()));
            case "design"->{
                Path baseline=run.resolve("baseline");if(!s.scenario.equals("greenfield"))stage(baseline,true);
                yield Map.of("baseline",manifest(baseline),"impact",s.scenario.equals("greenfield")?List.of("API","service","repository","UI","tests"):List.of(POLICY,"expiry acceptance test","reserved nullable SQL expiry field"),"model",advisor.review("architecture",s.outputs.get("requirements").toString()));
            }
            case "implementation"->{
                if(s.scenario.equals("greenfield"))stage(candidate,true);
                else {
                    Path baseline=run.resolve("baseline");
                    if(!manifest(baseline).equals(s.outputs.get("design").get("baseline")))throw new IOException("Baseline drift");
                    erase(candidate);copy(baseline,candidate);Files.copy(workspace.resolve(POLICY),candidate.resolve(POLICY),StandardCopyOption.REPLACE_EXISTING);
                }
                yield Map.of("manifest",manifest(candidate),"changed",s.scenario.equals("greenfield")?List.of("pom.xml","src"):List.of(POLICY));
            }
            case "tests"->{
                Path log=run.resolve("test.log");
                var command=new ArrayList<>(List.of(maven,"-B","-q","-Dtest=LinkApiTest,LinkServiceTest","test"));
                ProcessBuilder pb=new ProcessBuilder(command).directory(candidate.toFile()).redirectErrorStream(true).redirectOutput(log.toFile());
                // Never pass model credentials or configured production DB secrets to the child process.
                pb.environment().keySet().removeIf(k->k.startsWith("RELAY_")||k.equals("OPENAI_API_KEY")||k.startsWith("SPRING_"));
                var process=pb.start();if(!process.waitFor(180,TimeUnit.SECONDS)){process.destroyForcibly();throw new IOException("Candidate build timeout");}
                if(process.exitValue()!=0)throw new IOException("Candidate tests failed; inspect test.log");
                yield Map.of("passed",true,"logHash",sha(Files.readAllBytes(log)));
            }
            case "security"->{
                if(!manifest(candidate).equals(s.outputs.get("implementation").get("manifest")))throw new IOException("Candidate drift");
                for(String file:manifest(candidate).keySet())if(!file.equals("pom.xml")&&!file.startsWith("src/"))throw new IOException("Unexpected file");
                yield Map.of("checks",List.of("manifest integrity","allowlisted source paths","no untrusted model patches"),"note","Not a full SAST or dependency scan");
            }
            case "documentation"->{
                Path review=run.resolve("candidate-review.md");Files.writeString(review,"# Candidate review\n\n"+s.outputs.get("requirements")+"\n\nChanges: "+s.outputs.get("implementation").get("changed")+"\n\nLocal release only; production security and scaling require additional work.\n");
                yield Map.of("path",review.getFileName().toString(),"hash",sha(Files.readAllBytes(review)));
            }
            default->throw new IllegalArgumentException("Unknown agent "+n);
        };
    }
    record Result(Map<String,Object> out,List<String> errors,long elapsed){}
    private Result execute(Path run,RunState s,String node){
        long start=System.currentTimeMillis();List<String> errors=new ArrayList<>();
        for(int attempt=1;attempt<=2;attempt++)try{
            if(node.equals("tests")&&("fail-tests".equals(s.fault)||("retry-tests".equals(s.fault)&&attempt==1)))throw new IOException("Injected test failure");
            return new Result(agent(run,s,node),errors,System.currentTimeMillis()-start);
        }catch(Exception e){errors.add(e.getClass().getSimpleName()+": "+e.getMessage());}
        return new Result(null,errors,System.currentTimeMillis()-start);
    }
    private void rollback(Path run,RunState s)throws IOException{
        if(s.promotion==null)return;long start=System.currentTimeMillis();Path pointer=run.resolve("current-release.json");
        Object previous=s.promotion.get("previous");if(previous==null)Files.deleteIfExists(pointer);else write(pointer,previous);
        s.promotion=null;s.rollbacks++;long elapsed=System.currentTimeMillis()-start;s.recoveryMillis.add(elapsed);event(s,"rollback",Map.of("recoveryMillis",elapsed));save(run,s);
    }
    private void promote(Path run,RunState s)throws Exception{
        Path candidate=run.resolve("candidate");Map<String,String> bytes=manifest(candidate);
        for(String gate:GATES){var out=s.outputs.get(gate);if(out==null||!Objects.equals(out.get("revision"),s.revision)||!Objects.equals(out.get("inputs"),inputs(s,gate)))throw new IOException("Stale approval");}
        if(!bytes.equals(s.outputs.get("implementation").get("manifest"))||!bytes.equals(s.outputs.get("release_approval").get("manifest")))throw new IOException("Candidate drift");
        if(!sha(Files.readAllBytes(run.resolve("test.log"))).equals(s.outputs.get("tests").get("logHash"))||!sha(Files.readAllBytes(run.resolve("candidate-review.md"))).equals(s.outputs.get("documentation").get("hash")))throw new IOException("Evidence drift");
        Path version=run.resolve("releases/revision-"+s.revision);erase(version);copy(candidate,version);
        if(!manifest(version).equals(bytes))throw new IOException("Release copy mismatch");
        Path pointer=run.resolve("current-release.json");s.promotion=new LinkedHashMap<>();s.promotion.put("previous",Files.exists(pointer)?json.readValue(pointer.toFile(),Map.class):null);save(run,s);
        try{write(pointer,Map.of("release",run.relativize(version).toString(),"manifest",bytes));if("release".equals(s.fault))throw new IOException("Injected release fault");s.promotion=null;}
        catch(Exception e){rollback(run,s);throw e;}
        s.outputs.put("release",Map.of("path",run.relativize(version).toString(),"manifest",bytes));s.nodes.put("release","done");terminal(s,"released");event(s,"release_committed",s.outputs.get("release"));
    }
    public RunState advance(Path run)throws Exception{return locked(run,()->{
        RunState s=load(run);if(TERMINAL.contains(s.status))return s;
        if(s.promotion!=null){rollback(run,s);terminal(s,"failed");event(s,"safe_stop",Map.of("reason","Interrupted promotion"));save(run,s);return s;}
        s.nodes.replaceAll((n,st)->st.equals("running")?"pending":st);
        while(true){
            List<String> ready=GRAPH.keySet().stream().filter(n->"pending".equals(s.nodes.get(n))&&GRAPH.get(n).stream().allMatch(d->"done".equals(s.nodes.get(d)))).toList();
            if(ready.isEmpty())return s;
            String first=ready.getFirst();
            if(GATES.contains(first)){s.nodes.put(first,"waiting");s.status="waiting_approval";event(s,"approval_required",Map.of("gate",first,"inputs",inputs(s,first)));save(run,s);return s;}
            if(first.equals("release")){try{promote(run,s);}catch(Exception ex){s.nodes.put(first,"failed");terminal(s,"failed");event(s,"safe_stop",Map.of("reason",ex.getMessage()==null?"Release failure":ex.getMessage()));}save(run,s);return s;}
            for(String n:ready){s.nodes.put(n,"running");event(s,"agent_started",Map.of("node",n,"inputs",inputs(s,n)));}save(run,s);
            Map<String,Future<Result>> jobs=new LinkedHashMap<>();
            try(var workers=Executors.newFixedThreadPool(3)){for(String n:ready)jobs.put(n,workers.submit(()->execute(run,s,n)));}
            boolean failed=false;
            for(String n:ready){Result r=jobs.get(n).get();s.retries+=Math.max(0,r.errors.size()-(r.out==null?1:0));for(String error:r.errors)event(s,"attempt_failed",Map.of("node",n,"reason",error));
                if(r.out==null){s.nodes.put(n,"failed");failed=true;event(s,"fallback_safe_stop",Map.of("node",n));}
                else {s.outputs.put(n,r.out);s.nodes.put(n,"done");event(s,"agent_completed",Map.of("node",n,"outputHash",hash(r.out),"elapsedMillis",r.elapsed));
                    if(!r.errors.isEmpty()){s.recoveryMillis.add(r.elapsed);event(s,"retry_recovered",Map.of("node",n));}
                    if(r.out.containsKey("needsInput")){s.nodes.put(n,"waiting");s.status="waiting_clarification";save(run,s);return s;}
                }
            }
            if(failed){terminal(s,"failed");event(s,"safe_stop",Map.of("reason","Agent exhausted bounded attempts"));save(run,s);return s;}save(run,s);
        }
    });}
    public RunState status(Path run)throws Exception{return locked(run,()->load(run));}
    public Map<String,Object> summary(RunState s){Map<String,Object> m=new LinkedHashMap<>();m.put("scenario",s.scenario);m.put("status",s.status);m.put("revision",s.revision);m.put("nodes",s.nodes);m.put("retries",s.retries);m.put("rollbacks",s.rollbacks);m.put("latencyMillis",(s.finished==0?System.currentTimeMillis():s.finished)-s.created);m.put("meanRecoveryMillis",s.recoveryMillis.stream().mapToLong(Long::longValue).average().orElse(0));m.put("auditValid",verifyAudit(s));return m;}
}
