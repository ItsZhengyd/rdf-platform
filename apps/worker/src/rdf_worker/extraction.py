import json
import re
from abc import ABC, abstractmethod

import httpx

from .config import Settings
from .models import (
    Candidate,
    CapabilityRequirement,
    ExtractRequest,
    ExtractResponse,
)

CAPABILITIES = {
    "需求": ("requirement-analysis", "需求分析"),
    "访谈": ("customer-communication", "客户沟通"),
    "客户": ("customer-communication", "客户沟通"),
    "方案": ("solution-design", "方案设计"),
    "架构": ("solution-design", "方案设计"),
    "文档": ("technical-writing", "技术写作"),
    "说明书": ("technical-writing", "技术写作"),
    "写作": ("technical-writing", "技术写作"),
    "Java": ("java", "Java"),
    "接口": ("java", "Java"),
    "React": ("react", "React"),
    "前端": ("react", "React"),
    "测试": ("testing", "测试"),
    "联调": ("testing", "测试"),
    "上线": ("deployment", "部署"),
    "部署": ("deployment", "部署"),
}


class ExtractionProvider(ABC):
    @abstractmethod
    async def extract(self, request: ExtractRequest) -> ExtractResponse: ...


class FakeExtractionProvider(ExtractionProvider):
    """Deterministic provider for local development, CI and contract tests."""

    async def extract(self, request: ExtractRequest) -> ExtractResponse:
        candidates: list[Candidate] = []
        for line_number, raw_line in enumerate(request.text.splitlines(), start=1):
            line = raw_line.strip().lstrip("-*0123456789.、) ")
            if len(line) < 10 or not any(
                marker in line for marker in ("完成", "编写", "开发", "组织", "交付", "整理")
            ):
                continue

            hours_match = re.search(r"预计\s*(\d+(?:\.\d+)?)\s*小时", line)
            effort = float(hours_match.group(1)) if hours_match else 8.0
            title = re.split(r"[，。；]", line, maxsplit=1)[0][:80]
            requirements: dict[str, CapabilityRequirement] = {}
            for keyword, (code, label) in CAPABILITIES.items():
                if keyword.lower() in line.lower():
                    requirements[code] = CapabilityRequirement(
                        code=code, label=label, minLevel=3
                    )
            if not requirements:
                requirements["requirement-analysis"] = CapabilityRequirement(
                    code="requirement-analysis", label="需求分析", minLevel=2
                )

            deliverable_match = re.search(r"交付([^。；]+)", line)
            acceptance_match = re.search(r"(?:验收标准为|需)([^。；]+)", line)
            candidates.append(
                Candidate(
                    title=title,
                    description=line,
                    deliverable=(
                        deliverable_match.group(1).strip()
                        if deliverable_match
                        else f"{title}对应的可评审成果"
                    ),
                    acceptanceCriteria=(
                        acceptance_match.group(1).strip()
                        if acceptance_match
                        else "由项目负责人审阅并确认"
                    ),
                    effortHours=effort,
                    priority="HIGH" if "上线" in line or "阻塞" in line else "MEDIUM",
                    confidence=0.86,
                    evidenceLocator=f"line:{line_number}",
                    evidenceExcerpt=raw_line.strip()[:1_200],
                    requirements=list(requirements.values()),
                )
            )

        return ExtractResponse(
            extractorVersion="fake-rule-extractor/1.0.0",
            modelId="fake-deterministic",
            promptVersion="candidate-extraction/v1",
            candidates=candidates,
        )


class DeepSeekExtractionProvider(ExtractionProvider):
    SYSTEM_PROMPT = """你是企业项目材料任务抽取器。只能依据输入原文提取候选任务，不得补造事实。
输出严格 JSON，格式为：
{"candidates":[{"title":"...","description":"...","deliverable":"...","acceptanceCriteria":"...",
"effortHours":8,"priority":"LOW|MEDIUM|HIGH|CRITICAL","confidence":0.8,
"evidenceLocator":"line:12","evidenceExcerpt":"原文片段",
"requirements":[{"code":"requirement-analysis","label":"需求分析","minLevel":3}]}]}
能力 code 只能优先使用 requirement-analysis、customer-communication、solution-design、
technical-writing、java、react、testing、deployment。每个任务必须保留准确行号与短原文证据。
如果原文没有明确工时，结合工作内容给出保守估算并降低 confidence。"""

    def __init__(self, settings: Settings):
        if settings.deepseek_api_key is None:
            raise RuntimeError("AI_PROVIDER=deepseek requires DEEPSEEK_API_KEY")
        self._settings = settings

    async def extract(self, request: ExtractRequest) -> ExtractResponse:
        numbered_text = "\n".join(
            f"{index}: {line}" for index, line in enumerate(request.text.splitlines(), start=1)
        )
        payload = {
            "model": self._settings.deepseek_model,
            "messages": [
                {"role": "system", "content": self.SYSTEM_PROMPT},
                {
                    "role": "user",
                    "content": (
                        f"文件名：{request.filename}\n"
                        f"请以 JSON 提取候选任务：\n{numbered_text}"
                    ),
                },
            ],
            "response_format": {"type": "json_object"},
            "thinking": {"type": "disabled"},
            "temperature": 0.1,
            "max_tokens": 8_000,
        }
        headers = {
            "Authorization": f"Bearer {self._settings.deepseek_api_key.get_secret_value()}",
            "Content-Type": "application/json",
        }
        async with httpx.AsyncClient(timeout=self._settings.request_timeout_seconds) as client:
            response = await client.post(
                f"{self._settings.deepseek_base_url.rstrip('/')}/chat/completions",
                headers=headers,
                json=payload,
            )
            response.raise_for_status()
        body = response.json()
        content = body["choices"][0]["message"]["content"]
        parsed = json.loads(content)
        candidates = [Candidate.model_validate(item) for item in parsed.get("candidates", [])]
        return ExtractResponse(
            extractorVersion="deepseek-json-extractor/1.0.0",
            modelId=body.get("model", self._settings.deepseek_model),
            promptVersion="candidate-extraction/v1",
            candidates=candidates,
        )


def create_extraction_provider(settings: Settings) -> ExtractionProvider:
    if settings.ai_provider == "deepseek":
        return DeepSeekExtractionProvider(settings)
    return FakeExtractionProvider()
