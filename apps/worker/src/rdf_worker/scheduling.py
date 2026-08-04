import math
from datetime import timedelta

from ortools.sat.python import cp_model

from .models import ScheduledBlock, ScheduleRequest, ScheduleResponse, ScoreBreakdown


def capability_match(task, person) -> float:
    levels = {item.code: item.level for item in person.capabilities if item.confirmed}
    if not task.requirements:
        return 1.0
    ratios = [min(levels.get(req.code, 0) / req.min_level, 1.0) for req in task.requirements]
    return sum(ratios) / len(ratios)


def solve_schedule(request: ScheduleRequest) -> ScheduleResponse:
    model = cp_model.CpModel()
    slot_hours = request.slot_hours
    task_slots = [math.ceil(task.effort_hours / slot_hours) for task in request.tasks]
    person_slots = [math.floor(person.daily_capacity / slot_hours) for person in request.people]

    if any(slots == 0 for slots in person_slots):
        return _infeasible("至少一名参与排程的人员没有一个完整的最小连续时间块。")

    assigned = {}
    work = {}
    match_scores: dict[tuple[int, int], int] = {}
    for task_index, task in enumerate(request.tasks):
        viable_people = []
        for person_index, person in enumerate(request.people):
            score = capability_match(task, person)
            match_scores[(task_index, person_index)] = round(score * 100)
            if score >= 0.5:
                viable_people.append(person_index)
        if not viable_people:
            viable_people = list(range(len(request.people)))

        for person_index in range(len(request.people)):
            assigned[(task_index, person_index)] = model.new_bool_var(
                f"assigned_{task_index}_{person_index}"
            )
            if person_index not in viable_people:
                model.add(assigned[(task_index, person_index)] == 0)
            for day in range(request.horizon_days):
                var = model.new_int_var(
                    0,
                    person_slots[person_index],
                    f"work_{task_index}_{person_index}_{day}",
                )
                work[(task_index, person_index, day)] = var
                model.add(
                    var
                    <= person_slots[person_index] * assigned[(task_index, person_index)]
                )

        model.add(
            sum(assigned[(task_index, p)] for p in range(len(request.people))) == 1
        )
        model.add(
            sum(
                work[(task_index, p, day)]
                for p in range(len(request.people))
                for day in range(request.horizon_days)
            )
            == task_slots[task_index]
        )

    for person_index in range(len(request.people)):
        for day in range(request.horizon_days):
            model.add(
                sum(
                    work[(task_index, person_index, day)]
                    for task_index in range(len(request.tasks))
                )
                <= person_slots[person_index]
            )

    objective_terms = []
    for task_index in range(len(request.tasks)):
        priority_weight = {"LOW": 1, "MEDIUM": 2, "HIGH": 4, "CRITICAL": 8}[
            request.tasks[task_index].priority
        ]
        for person_index in range(len(request.people)):
            skill_gap = 100 - match_scores[(task_index, person_index)]
            objective_terms.append(skill_gap * 20 * assigned[(task_index, person_index)])
            for day in range(request.horizon_days):
                objective_terms.append(
                    (day + 1)
                    * priority_weight
                    * work[(task_index, person_index, day)]
                )
    model.minimize(sum(objective_terms))

    solver = cp_model.CpSolver()
    solver.parameters.max_time_in_seconds = 10
    solver.parameters.num_search_workers = 4
    status = solver.solve(model)
    if status not in (cp_model.OPTIMAL, cp_model.FEASIBLE):
        return _infeasible("人员容量、最小时间块和计划窗口无法同时满足。")

    blocks: list[ScheduledBlock] = []
    match_total = 0.0
    latest_day = 0
    for task_index, task in enumerate(request.tasks):
        person_index = next(
            p
            for p in range(len(request.people))
            if solver.value(assigned[(task_index, p)]) == 1
        )
        person = request.people[person_index]
        match = match_scores[(task_index, person_index)] / 100
        match_total += match
        missing = [
            req.label
            for req in task.requirements
            if next(
                (c.level for c in person.capabilities if c.confirmed and c.code == req.code),
                0,
            )
            < req.min_level
        ]
        for day in range(request.horizon_days):
            slots = solver.value(work[(task_index, person_index, day)])
            if slots:
                latest_day = max(latest_day, day)
                explanation = f"{person.name} 的能力匹配度为 {match:.0%}"
                if missing:
                    explanation += f"，存在能力缺口：{'、'.join(missing)}"
                else:
                    explanation += "，满足已确认的最低能力要求"
                blocks.append(
                    ScheduledBlock(
                        taskId=task.id,
                        personId=person.id,
                        date=request.start_date + timedelta(days=day),
                        hours=slots * slot_hours,
                        capabilityMatch=match,
                        explanation=explanation,
                    )
                )

    average_match = match_total / len(request.tasks)
    finish_penalty = float(latest_day)
    skill_penalty = round((1 - average_match) * 100, 2)
    return ScheduleResponse(
        status="FEASIBLE",
        expectedFinish=request.start_date + timedelta(days=latest_day),
        objectiveScore=float(solver.objective_value),
        scoreBreakdown=ScoreBreakdown(
            capabilityMatch=round(average_match, 4),
            skillGapPenalty=skill_penalty,
            finishPenalty=finish_penalty,
        ),
        explanation=(
            f"在 {request.horizon_days} 天窗口内完成 {len(request.tasks)} 项任务，"
            f"平均能力匹配度 {average_match:.0%}；每个时间块至少 {slot_hours} 小时。"
        ),
        blocks=sorted(blocks, key=lambda block: (block.date, block.person_id)),
    )


def _infeasible(reason: str) -> ScheduleResponse:
    return ScheduleResponse(
        status="INFEASIBLE",
        objectiveScore=0,
        scoreBreakdown=ScoreBreakdown(
            capabilityMatch=0,
            skillGapPenalty=0,
            finishPenalty=0,
        ),
        explanation=reason,
        conflicts=[reason],
    )
