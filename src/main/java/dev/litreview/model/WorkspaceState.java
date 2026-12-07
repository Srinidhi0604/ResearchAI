package dev.litreview.model;

import java.util.*;

public class WorkspaceState {
    public List<Paper> library = new ArrayList<>();
    public List<ResearchReport> reports = new ArrayList<>();
    public List<SystematicReview> reviews = new ArrayList<>();
    public List<ResearchRoutine> routines = new ArrayList<>();
    public List<AgentSession> sessions = new ArrayList<>();
    public List<String> teamMembers = new ArrayList<>();
    public long searches, extractions;
    public static class ResearchReport {
        public String id=UUID.randomUUID().toString(), question="", created=java.time.LocalDateTime.now().toString(), content="";
        public List<String> dois=new ArrayList<>();
    }
    public static class SystematicReview {
        public String id=UUID.randomUUID().toString(), title="", question="", criteria="", created=java.time.LocalDateTime.now().toString();
        public Map<String,String> decisions=new LinkedHashMap<>();
        public Map<String,String> reasons=new LinkedHashMap<>();
    }
    public static class ResearchRoutine {
        public String id=UUID.randomUUID().toString(), name="", query="", frequency="weekly", lastRun="", lastResult="";
        public boolean enabled=true;
    }
    public static class AgentSession {
        public String id=UUID.randomUUID().toString(), question="", response="", created=java.time.LocalDateTime.now().toString();
        public String phase="queued", mode="balanced", retrievalSummary="";
        public int candidatesRetrieved, sourcesScreened, sourcesSelected;
        public boolean viewOnly=false;
        public List<Paper> sources=new ArrayList<>();
    }
}
