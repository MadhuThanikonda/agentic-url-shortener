package com.relay.workflow;
import java.util.*;
/** Serializable workflow checkpoint; only the local engine mutates this state. */
public class RunState {
    public String id=UUID.randomUUID().toString();
    public String scenario,status="active",clarification,fault;
    public int revision=1,retries=0,rollbacks=0;
    public long created=System.currentTimeMillis(),finished=0;
    public Map<String,String> nodes=new LinkedHashMap<>();
    public Map<String,Map<String,Object>> outputs=new LinkedHashMap<>();
    public List<Map<String,Object>> audit=new ArrayList<>();
    public List<Long> recoveryMillis=new ArrayList<>();
    public Map<String,Object> promotion;
}
