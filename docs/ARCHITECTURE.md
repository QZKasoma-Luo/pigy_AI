# Architecture

> Maintained by the hub. Spokes read it, so keep it short and current.

## App
<One paragraph: what the app does and for whom.>

## Packages
| Package | Owns | Depends on |
|---|---|---|
| `core/` | shared models, repository interfaces, design system | nothing app-specific |
| `feature/<name>/` | one feature's UI and data | `core/` |

## Contracts
<The key interfaces and models, and the file each lives in.>

## Decisions
- <date>: <decision, and why>
