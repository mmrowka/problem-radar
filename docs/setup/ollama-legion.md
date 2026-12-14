# Local model server: Ollama on "Legion"

"Legion" is the home machine that runs the local LLM for this project.

| | |
|---|---|
| Machine | Lenovo Legion Y530-15 |
| CPU | Intel i7-8750H (6 cores / 12 threads) |
| RAM | 32 GB |
| GPU | NVIDIA GTX 1050, 4 GB VRAM (Pascal, CUDA compute capability 6.1) |
| OS | Ubuntu |
| Role | Ollama server on the home network; the app connects to it over HTTP |

Expected (to be measured in step 7): 3–4B models fit fully in 4 GB VRAM and are fast. 7–8B models are split between GPU and CPU and run at a few tokens per second. That is fine for learning, but slow for large eval runs.

---

## 1. Check the starting point

```bash
lsb_release -a                 # Ubuntu version
lspci | grep -i nvidia         # the GPU is visible
nvidia-smi                     # works only if the NVIDIA driver is already installed
free -h && df -h ~             # RAM and free disk (models take 2–6 GB each)
```

If `nvidia-smi` prints a table with "GeForce GTX 1050", skip to step 3.

## 2. NVIDIA driver

```bash
sudo apt update
ubuntu-drivers devices         # shows the "recommended" driver
sudo ubuntu-drivers install    # installs the recommended one
sudo reboot
```

After the reboot:

```bash
nvidia-smi                     # should show the GPU, driver version and CUDA version
```

Notes:
- Pascal cards (GTX 10xx) are supported by the 5xx driver branches. NVIDIA has said 580 is the last branch for Pascal. If `ubuntu-drivers` suggests something newer that does not support the card, install a specific version, for example `sudo apt install nvidia-driver-580`.
- **Secure Boot:** if the installer asks for a password to "enroll MOK", set one. After the reboot, the blue MOK screen appears. Choose *Enroll MOK* and enter that password. If you skip this, the driver will not load.
- You do not need to install the CUDA toolkit. Ollama ships its own CUDA libraries.

## 3. Install Ollama

Read the script before running it:

```bash
curl -fsSL https://ollama.com/install.sh -o /tmp/ollama-install.sh
less /tmp/ollama-install.sh
sh /tmp/ollama-install.sh
```

Check it:

```bash
systemctl status ollama --no-pager
ollama --version
journalctl -u ollama --no-pager | grep -iE "gpu|cuda|vram" | tail -5   # should mention the GTX 1050
```

If the log says "no compatible GPUs" or similar, go back to step 2 and check that `nvidia-smi` works.

## 4. Make it reachable from the home network

By default, Ollama listens only on `127.0.0.1`. To let other machines on the home network reach it:

```bash
sudo systemctl edit ollama
```

In the editor, add:

```ini
[Service]
Environment="OLLAMA_HOST=0.0.0.0:11434"
Environment="OLLAMA_KEEP_ALIVE=30m"
```

`OLLAMA_KEEP_ALIVE` keeps the model loaded for 30 minutes, so the first request after a pause is not slow.

```bash
sudo systemctl daemon-reload
sudo systemctl restart ollama
ss -ltnp | grep 11434          # should show 0.0.0.0:11434 or *:11434
```

Firewall (only if `ufw` is active, check with `sudo ufw status`):

```bash
sudo ufw allow from 192.168.0.0/24 to any port 11434 proto tcp
```

> **Security:** the Ollama API has **no authentication**. Anyone who can reach the port can use the model. Keep it on the home network only. **Never forward port 11434 on the router.**

Check the IP address of Legion:

```bash
ip -4 addr | grep inet
```

Tip: reserve this IP for Legion in the router (DHCP reservation), so the address does not change.

## 5. Keep Legion awake

Earlier, Legion was unreachable because it was asleep. For a server, do this:

```bash
# do not suspend when the lid is closed
sudo sed -i 's/^#\?HandleLidSwitch=.*/HandleLidSwitch=ignore/; s/^#\?HandleLidSwitchExternalPower=.*/HandleLidSwitchExternalPower=ignore/' /etc/systemd/logind.conf
sudo systemctl restart systemd-logind

# never suspend automatically
sudo systemctl mask sleep.target suspend.target hibernate.target hybrid-sleep.target
```

(To undo: `sudo systemctl unmask sleep.target suspend.target hibernate.target hybrid-sleep.target`.)

Optional: turn off Wi-Fi power saving. It causes slow, uneven response times (we measured 26–254 ms instead of 1–5 ms). A network cable is even better.

```bash
iw dev                                         # find the interface name, e.g. wlp7s0
sudo iw dev <interface> set power_save off     # until reboot
# permanent:
printf "[connection]\nwifi.powersave = 2\n" | sudo tee /etc/NetworkManager/conf.d/wifi-powersave-off.conf
sudo systemctl restart NetworkManager
```

## 6. Download models

```bash
ollama pull qwen3:4b             # main dev model, fits in 4 GB VRAM, supports tool calling
ollama pull qwen3:8b             # better quality, partly on CPU
ollama pull nomic-embed-text     # embeddings (stage 1)
ollama list
```

Note on "thinking" (measured 2026-12-02, Ollama 0.40.19): the `qwen3:4b` tag behaved like a thinking-only model. It ignored `"think": false` and `/no_think`, and wrote 450–600 tokens of reasoning into the answer (about 30 s for "say hello in Polish"). For daily work, use the **instruct** variant, which answers directly:

```bash
ollama pull qwen3:4b-instruct-2507-q4_K_M
```

Check which variant behaves how with a short prompt (step 8). Keep `qwen3:4b` only to compare "thinking vs direct" later.

## 7. Measure speed (notes for article 0)

```bash
ollama run qwen3:4b --verbose "Explain in 3 sentences what a vector database is. /no_think"
ollama run qwen3:8b --verbose "Explain in 3 sentences what a vector database is. /no_think"
```

In the output, look at:
- `load duration`: how long it took to load the model;
- `prompt eval rate`: how fast it reads the input (tokens/s);
- `eval rate`: **how fast it writes the answer (tokens/s)**. This is the main number.

While the model is loaded, run this in a second terminal:

```bash
ollama ps          # PROCESSOR column: "100% GPU" or e.g. "45%/55% CPU/GPU"
nvidia-smi         # VRAM usage
```

Fill in:

| Model | Size | Where (from `ollama ps`) | VRAM used | eval rate (tok/s) | load duration |
|---|---|---|---|---|---|
| qwen3:4b-instruct-2507-q4_K_M | 2.5 GB | ~94% GPU (3.03 of 3.22 GB in VRAM, ctx 4096) | ~3.0 GB | 19–23 | 3.3 s (cold) |
| qwen3:4b (thinking) | 2.5 GB | mostly GPU | ~2.8 GB | ~17 | – (941 tokens of reasoning for "say hello": 56 s) |
| qwen3:8b | 5.2 GB | | | | |

Measured 2026-12-02 over the API from another machine. Tool call (`count_posts`) with the instruct model: correct, 1.7 s. Embeddings (`nomic-embed-text`): ~14 texts/s (~120 tokens each).

## 8. Test from another machine

From the dev machine (replace the IP if it is different):

```bash
curl http://192.168.0.104:11434/api/tags
```

A simple chat request:

```bash
curl http://192.168.0.104:11434/api/chat -d '{
  "model": "qwen3:4b-instruct-2507-q4_K_M",
  "stream": false,
  "messages": [{"role": "user", "content": "Say hello in Polish."}]
}'
```

Tool calling (the model should answer with a `tool_calls` entry, not with text):

```bash
curl http://192.168.0.104:11434/api/chat -d '{
  "model": "qwen3:4b-instruct-2507-q4_K_M",
  "stream": false,
  "messages": [{"role": "user", "content": "How many posts mention n8n?"}],
  "tools": [{
    "type": "function",
    "function": {
      "name": "count_posts",
      "description": "Count Reddit posts that mention a keyword",
      "parameters": {
        "type": "object",
        "properties": {"keyword": {"type": "string"}},
        "required": ["keyword"]
      }
    }
  }]
}'
```

## Troubleshooting

| Problem | Check |
|---|---|
| `ollama ps` shows 100% CPU | `nvidia-smi` works? `journalctl -u ollama` mentions CUDA? Restart: `sudo systemctl restart ollama` |
| Not reachable from another machine | `ss -ltnp \| grep 11434` shows `0.0.0.0`? `ufw status`? Legion awake (`ping`)? Same IP? |
| Request "hangs" with `stream: false` | Nothing is returned until the whole answer is ready. A thinking model may write 500+ tokens first (~30 s at ~17 tok/s). Use `"stream": true` to see tokens as they come, or the instruct model |
| Very slow 8B model | Expected on 4 GB VRAM. Use `qwen3:4b` for daily work and 8B only for comparisons |
| Out of memory | Only one model loaded at a time: `ollama stop <model>`; check `free -h` |
| Driver not loading after install | Secure Boot / MOK enrollment (step 2) |

## Undo / remove

```bash
sudo systemctl disable --now ollama
sudo rm /etc/systemd/system/ollama.service
sudo rm -rf /etc/systemd/system/ollama.service.d
sudo rm /usr/local/bin/ollama
sudo rm -rf /usr/share/ollama ~/.ollama     # models
sudo userdel ollama; sudo groupdel ollama
```
