import pytest

from rdf_worker.extraction import FakeExtractionProvider
from rdf_worker.models import ExtractRequest


@pytest.mark.asyncio
async def test_fake_provider_preserves_source_evidence():
    response = await FakeExtractionProvider().extract(
        ExtractRequest(
            artifactId="artifact-1",
            filename="requirements.md",
            text="# 需求\n- 编写总体技术方案，预计 16 小时，需要方案设计和技术写作能力。",
        )
    )

    assert len(response.candidates) == 1
    candidate = response.candidates[0]
    assert candidate.evidence_locator == "line:2"
    assert candidate.effort_hours == 16
    assert {item.code for item in candidate.requirements} == {
        "solution-design",
        "technical-writing",
    }
