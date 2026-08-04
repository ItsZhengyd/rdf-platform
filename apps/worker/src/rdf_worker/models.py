from datetime import date
from typing import Literal

from pydantic import BaseModel, Field, model_validator


class CapabilityRequirement(BaseModel):
    code: str
    label: str
    min_level: int = Field(alias="minLevel", ge=1, le=5)

    model_config = {"populate_by_name": True}


class ExtractRequest(BaseModel):
    artifact_id: str = Field(alias="artifactId")
    filename: str
    text: str = Field(min_length=1, max_length=500_000)

    model_config = {"populate_by_name": True}


class Candidate(BaseModel):
    title: str = Field(min_length=2, max_length=240)
    description: str = Field(min_length=2)
    deliverable: str = Field(min_length=2)
    acceptance_criteria: str = Field(alias="acceptanceCriteria", min_length=2)
    effort_hours: float = Field(alias="effortHours", gt=0, le=10_000)
    priority: Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"] = "MEDIUM"
    confidence: float = Field(ge=0, le=1)
    evidence_locator: str = Field(alias="evidenceLocator")
    evidence_excerpt: str = Field(alias="evidenceExcerpt", max_length=1_200)
    requirements: list[CapabilityRequirement] = Field(min_length=1)

    model_config = {"populate_by_name": True}


class ExtractResponse(BaseModel):
    extractor_version: str = Field(alias="extractorVersion")
    model_id: str = Field(alias="modelId")
    prompt_version: str = Field(alias="promptVersion")
    candidates: list[Candidate]

    model_config = {"populate_by_name": True}


class PersonCapability(BaseModel):
    code: str
    label: str
    level: int = Field(ge=1, le=5)
    confirmed: bool = True


class ScheduleTask(BaseModel):
    id: str
    title: str
    effort_hours: float = Field(alias="effortHours", gt=0)
    priority: Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"] = "MEDIUM"
    deadline: date | None = None
    requirements: list[CapabilityRequirement]

    model_config = {"populate_by_name": True}


class SchedulePerson(BaseModel):
    id: str
    name: str
    daily_capacity: float = Field(alias="dailyCapacity", gt=0, le=24)
    capabilities: list[PersonCapability]

    model_config = {"populate_by_name": True}


class ScheduleRequest(BaseModel):
    project_id: str = Field(alias="projectId")
    start_date: date = Field(alias="startDate")
    horizon_days: int = Field(alias="horizonDays", default=20, ge=1, le=120)
    slot_hours: int = Field(alias="slotHours", default=2, ge=1, le=8)
    tasks: list[ScheduleTask] = Field(min_length=1)
    people: list[SchedulePerson] = Field(min_length=1)

    model_config = {"populate_by_name": True}

    @model_validator(mode="after")
    def capacity_must_cover_work(self) -> "ScheduleRequest":
        capacity = sum(p.daily_capacity for p in self.people) * self.horizon_days
        work = sum(t.effort_hours for t in self.tasks)
        if capacity < work:
            raise ValueError(
                f"planning horizon capacity {capacity}h is below required work {work}h"
            )
        return self


class ScoreBreakdown(BaseModel):
    capability_match: float = Field(alias="capabilityMatch")
    skill_gap_penalty: float = Field(alias="skillGapPenalty")
    finish_penalty: float = Field(alias="finishPenalty")

    model_config = {"populate_by_name": True}


class ScheduledBlock(BaseModel):
    task_id: str = Field(alias="taskId")
    person_id: str = Field(alias="personId")
    date: date
    hours: float
    capability_match: float = Field(alias="capabilityMatch")
    explanation: str

    model_config = {"populate_by_name": True}


class ScheduleResponse(BaseModel):
    status: Literal["FEASIBLE", "INFEASIBLE"]
    expected_finish: date | None = Field(alias="expectedFinish", default=None)
    objective_score: float = Field(alias="objectiveScore", default=0)
    score_breakdown: ScoreBreakdown = Field(alias="scoreBreakdown")
    explanation: str
    blocks: list[ScheduledBlock] = []
    conflicts: list[str] = []

    model_config = {"populate_by_name": True}
