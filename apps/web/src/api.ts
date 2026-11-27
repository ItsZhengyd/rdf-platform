export const ACTOR_ID = "00000000-0000-0000-0000-000000000101";

export interface Project {
  id: string;
  uri: string;
  name: string;
  description: string;
  deadline: string;
  status: string;
}

export interface CapabilityRequirement {
  code: string;
  label: string;
  minLevel: number;
}

export interface Artifact {
  id: string;
  projectId: string;
  uri: string;
  filename: string;
  status: string;
  errorMessage?: string;
  uploadedBy?: string;
}

export interface Candidate {
  id: string;
  artifactId: string;
  status: "NEEDS_REVIEW" | "CONFIRMED" | "REJECTED";
  title: string;
  description: string;
  deliverable: string;
  acceptanceCriteria: string;
  effortHours: number;
  priority: string;
  confidence: number;
  evidenceLocator: string;
  evidenceExcerpt: string;
  modelId: string;
  promptVersion: string;
  requirements: CapabilityRequirement[];
}

export interface Task {
  id: string;
  projectId: string;
  uri: string;
  title: string;
  deliverable: string;
  acceptanceCriteria: string;
  effortHours: number;
  priority: string;
  status: string;
  requirements: CapabilityRequirement[];
}

export interface Capability {
  uri: string;
  code: string;
  label: string;
  level: number;
  confirmed: boolean;
  revision: number;
}

export interface Person {
  id: string;
  uri: string;
  name: string;
  title: string;
  active: boolean;
  dailyCapacity: number;
  capabilities: Capability[];
  roleBindings: Array<Record<string, unknown>>;
  pendingReviewCount: number;
}

export interface CapabilityTerm {
  uri: string;
  code: string;
  label: string;
  definition: string;
  status: string;
  semanticRevision: number;
  stale: boolean;
}

export interface CapabilityClaim {
  id: string;
  personId: string;
  personName: string;
  capabilityUri: string;
  capabilityCode: string;
  capabilityLabel: string;
  level: number;
  status: string;
  revision: number;
  version: number;
}

export interface ProfileChangeRequest {
  id: string;
  personId: string;
  personName: string;
  fieldName: string;
  previousValue: string;
  proposedValue: string;
  status: string;
  version: number;
}

export interface CapabilityTermProposal {
  id: string;
  proposedCode: string;
  proposedLabel: string;
  definition: string;
  status: string;
  publicationError?: string;
  version: number;
}

export interface ReviewQueue {
  capabilityClaims: CapabilityClaim[];
  profileChanges: ProfileChangeRequest[];
  termProposals: CapabilityTermProposal[];
}

export interface Suggestion {
  personId: string;
  personName: string;
  jobTitle: string;
  score: number;
  capabilityMatch: number;
  availableCapacity: number;
  gaps: string[];
  explanation: {
    roleUsedAsHardFilter: boolean;
    summary: string;
  };
}

export interface TimeBlock {
  id: string;
  personId: string;
  personName: string;
  taskId: string;
  taskTitle: string;
  date: string;
  hours: number;
  status: string;
  actualHours?: number;
  explanation?: string;
}

export interface SchedulePlan {
  id: string;
  projectId: string;
  uri: string;
  status:
    | "DRAFT"
    | "SUBMITTED"
    | "APPROVED"
    | "REJECTED"
    | "ACTIVE"
    | "SUPERSEDED";
  expectedFinish: string;
  objectiveScore: number;
  scoreBreakdown: Record<string, number>;
  explanation: string;
  submittedBy?: string;
  approvedBy?: string;
  blocks: TimeBlock[];
}

export interface Graph {
  available: boolean;
  warning?: string;
  nodes: Array<{
    id: string;
    uri: string;
    type: string;
    label: string;
    properties: Record<string, unknown>;
  }>;
  edges: Array<{ id: string; source: string; target: string; relation: string }>;
  meta: Record<string, unknown>;
}

export interface ProjectEvidenceSummary {
  counts: Record<string, number>;
  recentEvidence: Array<{
    uri: string;
    type: string;
    label: string;
    status: string;
    createdAt: string;
  }>;
  projection: {
    status: string;
    semanticRevision: number;
    lastProjectedAt?: string;
    lastError?: string;
    fusekiAvailable: boolean;
  };
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(path, {
    ...init,
    headers: {
      "X-Actor-Id": ACTOR_ID,
      ...init?.headers,
    },
  });
  if (!response.ok) {
    const problem = (await response.json().catch(() => null)) as
      | { detail?: string; title?: string }
      | null;
    throw new Error(problem?.detail ?? problem?.title ?? `请求失败（${response.status}）`);
  }
  if (response.status === 204) return undefined as T;
  return response.json() as Promise<T>;
}

export const api = {
  projects: () => request<Project[]>("/api/projects"),
  project: (projectId: string) => request<Project>(`/api/projects/${projectId}`),
  createProject: (input: { name: string; description: string; deadline?: string }) =>
    request<Project>("/api/projects", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(input),
    }),
  people: () => request<Person[]>("/api/people"),
  tasks: (projectId: string) =>
    request<Task[]>(`/api/tasks?projectId=${encodeURIComponent(projectId)}`),
  upload: (projectId: string, file: File) => {
    const body = new FormData();
    body.append("file", file);
    return request<Artifact>(`/api/projects/${projectId}/artifacts`, { method: "POST", body });
  },
  replaceArtifact: (artifactId: string, file: File, forceRename = false) => {
    const body = new FormData();
    body.append("file", file);
    return request<Artifact>(`/api/artifacts/${artifactId}/replace?forceRename=${forceRename ? "true" : "false"}`, {
      method: "POST",
      body,
    });
  },
  extract: (artifactId: string) =>
    request<Artifact>(`/api/artifacts/${artifactId}/extract`, { method: "POST" }),
  candidates: (artifactId: string) =>
    request<Candidate[]>(`/api/artifacts/${artifactId}/task-candidates`),
  confirm: (candidateId: string) =>
    request<Task>(`/api/task-candidates/${candidateId}/confirm`, { method: "POST" }),
  reject: (candidateId: string) =>
    request<void>(`/api/task-candidates/${candidateId}/reject`, { method: "POST" }),
  suggestions: (taskId: string) =>
    request<Suggestion[]>(`/api/tasks/${taskId}/assignee-suggestions`),
  simulate: (projectId: string) =>
    request<SchedulePlan>("/api/schedule-plans/simulate", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        projectId,
        startDate: new Date().toISOString().slice(0, 10),
        horizonDays: 30,
      }),
    }),
  submit: (planId: string) =>
    request<SchedulePlan>(`/api/schedule-plans/${planId}/submit`, { method: "POST" }),
  approve: (planId: string) =>
    request<SchedulePlan>(`/api/schedule-plans/${planId}/decisions`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ approved: true, comment: "项目排程审批通过" }),
    }),
  apply: (planId: string) =>
    request<SchedulePlan>(`/api/schedule-plans/${planId}/apply`, { method: "POST" }),
  myWork: () => request<TimeBlock[]>("/api/me/time-blocks"),
  projectSummary: (projectId: string) =>
    request<ProjectEvidenceSummary>(`/api/governance/projects/${projectId}/summary`),
  graph: (projectId: string, options = "") =>
    request<Graph>(`/api/governance/projects/${projectId}/graph${options ? `?${options}` : ""}`),
  expertGraph: (options = "") =>
    request<Graph>(`/api/governance/expert/graph${options ? `?${options}` : ""}`),
  capabilityTerms: (query = "") =>
    request<CapabilityTerm[]>(`/api/capability-terms?q=${encodeURIComponent(query)}`),
  capabilityClaims: (personId: string) =>
    request<CapabilityClaim[]>(`/api/people/${personId}/capability-claims`),
  profileChanges: (personId: string) =>
    request<ProfileChangeRequest[]>(`/api/people/${personId}/profile-change-requests`),
  submitCapabilityClaim: (personId: string, input: { capabilityUri: string; level: number; reason: string }) =>
    request<CapabilityClaim>(`/api/people/${personId}/capability-claims`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(input),
    }),
  submitCapacity: (personId: string, input: { value: number; reason: string }) =>
    request<ProfileChangeRequest>(`/api/people/${personId}/daily-capacity-requests`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(input),
    }),
  proposeCapabilityTerm: (input: { code: string; label: string; definition: string }) =>
    request<CapabilityTermProposal>("/api/capability-term-proposals", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(input),
    }),
  reviewQueue: () => request<ReviewQueue>("/api/capability-reviews"),
  decideClaim: (id: string, version: number, approved: boolean) =>
    request<CapabilityClaim>(`/api/capability-claims/${id}/decision`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ expectedVersion: version, approved, comment: "工作空间资源负责人确认" }),
    }),
  decideProfileChange: (id: string, version: number, approved: boolean) =>
    request<ProfileChangeRequest>(`/api/profile-change-requests/${id}/decision`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ expectedVersion: version, approved, comment: "工作空间资源负责人确认" }),
    }),
  decideTermProposal: (id: string, version: number, approved: boolean) =>
    request<CapabilityTermProposal>(`/api/capability-term-proposals/${id}/decision`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ expectedVersion: version, approved, comment: "受控词表治理确认" }),
    }),
};
