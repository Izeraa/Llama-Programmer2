#!/bin/bash
git init
git add -A
git commit -m "Llama Programmer completo separado do WaylandDroid"
git remote add origin https://github.com/Izeraa/Llama-Programmer.git 2>/dev/null || git remote set-url origin https://github.com/Izeraa/Llama-Programmer.git
git branch -M main
git push -f origin main
