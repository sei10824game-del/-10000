#!/usr/bin/env python3
"""Opt-in OpenCL distance-filter lab, no Minecraft dependencies or production changes."""
import argparse
import json
import statistics
import time
import numpy as np
import pyopencl as cl

SOURCE = r"""
#pragma OPENCL EXTENSION cl_khr_fp64 : enable
#pragma OPENCL FP_CONTRACT OFF
__kernel void distance_mask(__global const double *x, __global const double *y,
                            __global const double *z, double limit,
                            __global uchar *mask, int n) {
    int i = get_global_id(0);
    if(i < n) {
        double xx=x[i]*x[i], yy=y[i]*y[i], zz=z[i]*z[i];
        mask[i]=(uchar)((xx+yy)+zz<=limit);
    }
}
"""

def reference(x,y,z,limit):
    with np.errstate(over="ignore",invalid="ignore",under="ignore"):
        return ((x*x+y*y)+z*z<=limit).astype(np.uint8)

def select(kind):
    try:
        platforms=cl.get_platforms()
    except cl.LogicError:
        return None
    dtype=cl.device_type.GPU if kind=="gpu" else cl.device_type.CPU
    for platform in platforms:
        for d in platform.get_devices():
            if d.type & dtype and d.available and d.compiler_available and d.double_fp_config:
                return d
    return None

class Probe:
    def __init__(self,device,max_size):
        self.context=cl.Context([device])
        self.queue=cl.CommandQueue(self.context)
        self.program=cl.Program(self.context,SOURCE).build()
        self.kernel=cl.Kernel(self.program,"distance_mask")
        flags=cl.mem_flags
        self.buffers=[cl.Buffer(self.context,flags.READ_ONLY,size=max_size*8) for _ in range(3)]
        self.output=cl.Buffer(self.context,flags.WRITE_ONLY,size=max_size)
        self.host=np.empty(max_size,dtype=np.uint8)
    def run(self,x,y,z,limit):
        n=len(x)
        if n==0:return self.host[:0]
        for buf,arr in zip(self.buffers,(x,y,z)):
            cl.enqueue_copy(self.queue,buf,arr,is_blocking=False)
        self.kernel(self.queue,(n,),None,*self.buffers,np.float64(limit),self.output,np.int32(n))
        cl.enqueue_copy(self.queue,self.host[:n],self.output,is_blocking=True)
        return self.host[:n]

def verify(probe):
    rng=np.random.default_rng(10824)
    special=np.array([0.,-0.,np.nan,np.inf,-np.inf,np.finfo(np.float64).max,
                      np.nextafter(0.,1.),1.,np.nextafter(1.,0.),np.nextafter(1.,2.)])
    checked=0
    for i in range(256):
        n=int(rng.integers(0,2049))
        x,y,z=(rng.uniform(-128,128,n) for _ in range(3))
        for a in (x,y,z):
            if n and i%3==0:a[::11]=rng.choice(special,size=len(a[::11]))
        limit=float(rng.uniform(0,16384))
        if i%7==0:limit=float(rng.choice(special))
        if n and i%5==0:
            k=int(rng.integers(n))
            with np.errstate(all="ignore"):
                limit=float((x[k]*x[k]+y[k]*y[k])+z[k]*z[k])
        expected=reference(x,y,z,limit)
        actual=probe.run(x,y,z,limit)
        if not np.array_equal(expected,actual):
            raise AssertionError(f"distance mask differs at batch {i}")
        if not np.array_equal(np.flatnonzero(expected),np.flatnonzero(actual)):
            raise AssertionError("candidate order differs")
        checked+=n
    return checked

def measure(probe,n):
    rng=np.random.default_rng(10824+n)
    x,y,z=(rng.uniform(-128,128,n) for _ in range(3))
    limit=4096.
    def cpu():
        return np.flatnonzero(reference(x,y,z,limit))
    def device():
        return np.flatnonzero(probe.run(x,y,z,limit))
    for _ in range(8):
        cpu();device()
    a=[];b=[]
    for i in range(21):
        for fn,values in ((cpu,a),(device,b)) if i%2==0 else ((device,b),(cpu,a)):
            start=time.perf_counter_ns()
            indices=fn()
            values.append(time.perf_counter_ns()-start)
        if not np.array_equal(cpu(),device()):raise AssertionError("benchmark mismatch")
    ca,cb=statistics.median(a)/1e6,statistics.median(b)/1e6
    return {"count":n,"cpu_numpy_ms":ca,"opencl_transfer_compute_extract_ms":cb,"cpu_over_opencl":ca/cb}

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--device",choices=["gpu","cpu"],default="gpu")
    p.add_argument("--require-device",action="store_true")
    args=p.parse_args()
    d=select(args.device)
    if d is None:
        print(json.dumps({"status":"skipped","reason":"no requested OpenCL device with FP64","requested":args.device}))
        return 1 if args.require_device else 0
    probe=Probe(d,65536)
    checked=verify(probe)
    report={"status":"verified","requested":args.device,"device":d.name.strip(),"vendor":d.vendor.strip(),
            "driver":d.driver_version,"verified_decisions":checked,"results":[measure(probe,n) for n in (64,256,1024,4096,16384,65536)],
            "scope":"prefilled arrays; device transfers and ordered extraction included; no Minecraft object packing; CPU reference is NumPy"}
    print(json.dumps(report,indent=2))
    return 0

if __name__=="__main__":
    raise SystemExit(main())
