"""Put a 60 ms chirp in the final block to detect loss when stopping."""
from pathlib import Path
import numpy as np
file=Path("fixtures/test.pcm")
pcm=np.fromfile(file,"<i2")
t=np.arange(960)/16000
pcm[-960:]=np.rint(8000*np.sin(2*np.pi*(450*t+9500*t*t))*np.hanning(960))
pcm.tofile(file)
