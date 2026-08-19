# CASPER Architecture

```text
VOICE / TEXT / SCREEN / CAMERA / NOTIFICATIONS
                    |
                    v
              CASPER RUNTIME
                    |
      +-------------+--------------+
      |             |              |
      v             v              v
   MEMORY       AGENT ENGINE    PERMISSIONS
      |             |              |
      +-------------+--------------+
                    |
                    v
              TYPED TOOL REGISTRY
        +-----------+-----------+
        |           |           |
        v           v           v
     ANDROID       WEB       CONNECTORS
        |                       |
        +-----------+-----------+
                    |
                    v
              LOCAL LLM CORE
          LiteRT-LM / swappable
                    |
                    v
              RESPONSE/ACTION
```

The LLM is not the operating system. It is one replaceable reasoning component inside CASPER. Tool execution, permissions, memory, audit history, device control, integrations, and security remain owned by the CASPER runtime.

## Autonomy policy

Read-only and low-risk actions can execute automatically. Write/sensitive actions become pending actions and require explicit confirmation in the current build. Destructive actions will remain confirmation-gated. Financial writes are disabled; future finance integrations are read-only by default.

## Agent protocol

v0.2 adds a model-independent planner/executor loop. The local model can request one typed tool at a time using a constrained JSON directive. CASPER executes the tool through the permission engine, returns the result to the reasoning loop, and continues toward the original objective for up to eight steps. This protocol is intentionally independent of LiteRT-LM's native tool-call API so the operating system remains model/provider agnostic; native tool-call adapters can replace the JSON bridge later.
