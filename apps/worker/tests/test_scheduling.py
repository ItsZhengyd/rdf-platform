from datetime import date

from rdf_worker.models import ScheduleRequest
from rdf_worker.scheduling import solve_schedule


def test_solver_uses_capability_instead_of_job_title():
    request = ScheduleRequest.model_validate(
        {
            "projectId": "project-1",
            "startDate": "2026-08-04",
            "horizonDays": 5,
            "slotHours": 2,
            "tasks": [
                {
                    "id": "task-1",
                    "title": "编写技术方案",
                    "effortHours": 8,
                    "priority": "HIGH",
                    "requirements": [
                        {"code": "solution-design", "label": "方案设计", "minLevel": 3}
                    ],
                }
            ],
            "people": [
                {
                    "id": "developer",
                    "name": "开发人员",
                    "dailyCapacity": 6,
                    "capabilities": [
                        {
                            "code": "solution-design",
                            "label": "方案设计",
                            "level": 4,
                            "confirmed": True,
                        }
                    ],
                },
                {
                    "id": "manager",
                    "name": "技术经理",
                    "dailyCapacity": 6,
                    "capabilities": [
                        {
                            "code": "solution-design",
                            "label": "方案设计",
                            "level": 1,
                            "confirmed": True,
                        }
                    ],
                },
            ],
        }
    )

    result = solve_schedule(request)

    assert result.status == "FEASIBLE"
    assert {block.person_id for block in result.blocks} == {"developer"}
    assert sum(block.hours for block in result.blocks) == 8
    assert result.expected_finish == date(2026, 8, 5)
