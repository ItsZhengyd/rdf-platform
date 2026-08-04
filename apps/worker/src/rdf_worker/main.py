from fastapi import FastAPI

from .config import settings
from .extraction import create_extraction_provider
from .models import ExtractRequest, ExtractResponse, ScheduleRequest, ScheduleResponse
from .scheduling import solve_schedule

app = FastAPI(
    title="RDF Platform Worker",
    version="0.1.0",
    description="Versioned document intelligence and constraint scheduling boundary.",
)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "UP", "provider": settings.ai_provider}


@app.post("/api/v1/extract-candidates", response_model=ExtractResponse)
async def extract_candidates(request: ExtractRequest) -> ExtractResponse:
    provider = create_extraction_provider(settings)
    return await provider.extract(request)


@app.post("/api/v1/schedule", response_model=ScheduleResponse)
def schedule(request: ScheduleRequest) -> ScheduleResponse:
    return solve_schedule(request)
