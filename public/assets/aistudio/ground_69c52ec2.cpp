/*

GROUND.CPP - Ground object code

Revision History:

03/26/98	MR	Hacked from years of stuff

*/

#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
#include <ctype.h>

#include "global.h"
#include "main.h"
#include "ground.h"
#include "texlist.h"
#include "engine.h"
#include "keys.h"
#include "2d.h"
#include "span.h"
#include "vga.h"
#include "matrix.h"
#include "64bit.h"
#include "int.h"
#include "spline.h"
#include "polygon.h"
#include "simmath.h"
#include "simobj.h"
#include "light.h"
#include "game.h"
#include "3d.h"
#include "model.h"
#include "weather.h"
#include "groundsh.h"
#include "envlgt.h"
#include "edittool.h"
#include "objren.h"
#include "mini3d.h"
#include "smodel.h"
#include "editor.h"
#include "view.h"
#include "hicolor.h"
#include "platform.h"
#include "profile.h"
#include "special.h"
#include "demo.h"
#include "visual.h"

/////////////////////////////////////////////////////////////////////////////
//
// Global class definition
//
/////////////////////////////////////////////////////////////////////////////

CGround	ourGround;
CGround	*gGround = &ourGround;

textureStruct	globalTexture = { MRGL_TEXTURE,0,"GLOBAL.RAW" };

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern int	deltaT;
extern vertexStruct	vertexList[];

extern int	m1,m2,m3,m4,m5,m6,m7,m8,m9;
extern int	im1,im2,im3,im4,im5,im6,im7,im8,im9;
extern int	origM1,origM2,origM3,origM4,origM5,origM6,origM7,origM8,origM9;

extern int	flatShadeFlag;
extern int	perspectiveFlag;
extern int	groundShadowFlag;
extern int	groundMirrorFlag;

extern int	gReflectionFlag;

#ifdef WINCE
extern "C" void __asm(const char *,...);
#endif

extern int	gDrawDetailTexture;

extern int	gMakeDCFiles;

extern int	gBlackAndWhiteFlag;

/////////////////////////////////////////////////////////////////////////////
//
// Globals
//
/////////////////////////////////////////////////////////////////////////////

// NOTE: This list should match the groundType enum list!!

char	*groundTypeList[] = {
	"Default",
	"Cement",
	"Dirt",
	"Water (Not used)",
	"Mud",
	"Sand",
	"Grass",
	"Gravel",
	"Ice",
	"Snow",
	"Metal",
	"Wood",
	"Rock",
	"Water2 (Not used)",
	"Train track"
};

// NOTE: This list should match the groundScrubType enum list!!

char	*groundScrubTypeList[] = {
	"None",
	"Sparse",
	"Medium",
	"Dense"
};

/////////////////////////////////////////////////////////////////////////////
//
// Locals
//
/////////////////////////////////////////////////////////////////////////////

static CSpline	s25,s50,s75;

static int	lightning;
static int	useGroundLights = 0;
static int	fullShadowFlag = 0;

static int	waterHeight;
static float	fWaterHeight;

#ifdef WINCE
const int	worldPointCount = 4096;
#else
const int	worldPointCount = 8192;
#endif

//static STVertex	worldPoint[worldPointCount];
static unsigned char	worldCode[worldPointCount];

static SVertex	*vList;
static SD3DLVertex	*clipList;

#ifdef WINCE
const int	cacheSize = 32;
const int	tagMask = 0x1f;
#else
const int	cacheSize = 64;
const int	tagMask = 0x3f;
#endif

static SVertex	*vertexCacheAlloc = 0;

static SVertex	*vertexCache[cacheSize * cacheSize];
static unsigned short	faceCache[cacheSize * cacheSize][cacheSize * 3];
static int	vertexCacheTag[cacheSize * cacheSize];
static unsigned int	vertexCount[cacheSize * cacheSize];
static unsigned int	faceCount[cacheSize * cacheSize];
static unsigned char	clipped[cacheSize * cacheSize];

static int	lastTexture;

const int	maxVertexCount = 512;
const int	maxPolyCount = 2048;
const int	maxVertexCount2 = 400;

//static int	listTexture;
static int	vListCount;
static unsigned short	vPolyList[maxPolyCount * 3];
static unsigned int	vPolyCount;


static int	clipListCount;
static unsigned short	clipPolyList[maxPolyCount * 3];
static unsigned int	clipPolyCount;

#ifndef WINCE
static unsigned char	bitTable[8] = { 1,2,4,8,16,32,64,128 };
static unsigned char	rayData[1024 * 1024 / 8];
#endif

static unsigned int	waterColor;

static int	meshStride = 0;

#define MAX_DETAIL_TILES	1024

static int	detailCount;
static int	detailList[MAX_DETAIL_TILES];

static textureStruct detailTexture = { MRGL_TEXTURE,0,"DETAIL.RAW" };

static SD3DLVertex	*wList;

static int	maxDetailSq,medDetailSq;

//static float	controlPointArray[256][256];

static float	viewTargetX,viewTargetZ;
static int	viewTargetXP,viewTargetZP;

const int	useMultiTexture = 0;

// Random vegitation system

static textureStruct	grassTexture = { MRGL_TEXTURE,0,"MGRASS1.RAW" };

#ifdef WINCE
const int	kMaxScrub = 8;
#else
const int	kMaxScrub = 32;
#endif
const int	kVegRepeat = 8;

extern int	gScrubCheat;

static float	vegRandX[kVegRepeat][kVegRepeat][kMaxScrub];	// 2KB
static float	vegRandZ[kVegRepeat][kVegRepeat][kMaxScrub];	// 2KB
static float	vegRandSize[kVegRepeat][kVegRepeat][kMaxScrub];	// 2KB
static char	vegRandType[kVegRepeat][kVegRepeat][kMaxScrub];	// 512 bytes

static float	vegCacheHeight[cacheSize * cacheSize][kMaxScrub];	// 32KB
static int	vegCacheTag[cacheSize * cacheSize];		// 4KB

static float	fogMax;

// Back clipper

static SVertex	*outVList;
static unsigned short	outPList[100 * 3 * 2];
static float	userA,userB,userC,userD;

#ifdef WINCE

// Dreamcast matrix

static float	mat[16];

#endif

// Profiler tags

PROFILE_DEFINE_TAG(rotateGround);
PROFILE_DEFINE_TAG(drawTheGround);
PROFILE_DEFINE_TAG(checkTiles);
PROFILE_DEFINE_TAG(qsortTiles);
//PROFILE_DEFINE_TAG(fgroundHeight);
//PROFILE_DEFINE_TAG(fgroundNormal);
//PROFILE_DEFINE_TAG(fgroundNormalHeight);

/////////////////////////////////////////////////////////////////////////////
//
// Water system variables
//
/////////////////////////////////////////////////////////////////////////////

#define	MAX_WATER_TEXTURE	32

static textureStruct	waterTexture[MAX_WATER_TEXTURE] = {
	{ MRGL_TEXTURE,	0, "waterx00.RAW" },
	{ MRGL_TEXTURE,	0, "waterx01.RAW" },
	{ MRGL_TEXTURE,	0, "waterx02.RAW" },
	{ MRGL_TEXTURE,	0, "waterx03.RAW" },
	{ MRGL_TEXTURE,	0, "waterx04.RAW" },
	{ MRGL_TEXTURE,	0, "waterx05.RAW" },
	{ MRGL_TEXTURE,	0, "waterx06.RAW" },
	{ MRGL_TEXTURE,	0, "waterx07.RAW" },
	{ MRGL_TEXTURE,	0, "waterx08.RAW" },
	{ MRGL_TEXTURE,	0, "waterx09.RAW" },
	{ MRGL_TEXTURE,	0, "waterx10.RAW" },
	{ MRGL_TEXTURE,	0, "waterx11.RAW" },
	{ MRGL_TEXTURE,	0, "waterx12.RAW" },
	{ MRGL_TEXTURE,	0, "waterx13.RAW" },
	{ MRGL_TEXTURE,	0, "waterx14.RAW" },
	{ MRGL_TEXTURE,	0, "waterx15.RAW" },
	{ MRGL_TEXTURE,	0, "waterx16.RAW" },
	{ MRGL_TEXTURE,	0, "waterx17.RAW" },
	{ MRGL_TEXTURE,	0, "waterx18.RAW" },
	{ MRGL_TEXTURE,	0, "waterx19.RAW" },
	{ MRGL_TEXTURE,	0, "waterx20.RAW" },
	{ MRGL_TEXTURE,	0, "waterx21.RAW" },
	{ MRGL_TEXTURE,	0, "waterx22.RAW" },
	{ MRGL_TEXTURE,	0, "waterx23.RAW" },
	{ MRGL_TEXTURE,	0, "waterx24.RAW" },
	{ MRGL_TEXTURE,	0, "waterx25.RAW" },
	{ MRGL_TEXTURE,	0, "waterx26.RAW" },
	{ MRGL_TEXTURE,	0, "waterx27.RAW" },
	{ MRGL_TEXTURE,	0, "waterx28.RAW" },
	{ MRGL_TEXTURE,	0, "waterx29.RAW" },
	{ MRGL_TEXTURE,	0, "waterx30.RAW" },
	{ MRGL_TEXTURE,	0, "waterx31.RAW" }
};

static int	origWaterHeight;
static float	waterTideHeight;
static int	waterTidePeriod;
static int	waterLevelTime;
static int	waterFrame;
static int	waterFrameTime;
static int	waterTimePerFrame;
static int	waterOpacity;
static int	waterR;
static int	waterG;
static int	waterB;

/////////////////////////////////////////////////////////////////////////////
//
// Dreamcast matrix loading
//
/////////////////////////////////////////////////////////////////////////////

#ifdef WINCE
static void	loadDCMatrix() {
	__asm(
		"frchg\n"
		"fmov.s @r4+,fr0\n"
		"fmov.s @r4+,fr1\n"
		"fmov.s @r4+,fr2\n"
		"fmov.s @r4+,fr3\n"
		"fmov.s @r4+,fr4\n"
		"fmov.s @r4+,fr5\n"
		"fmov.s @r4+,fr6\n"
		"fmov.s @r4+,fr7\n"
		"fmov.s @r4+,fr8\n"
		"fmov.s @r4+,fr9\n"
		"fmov.s @r4+,fr10\n"
		"fmov.s @r4+,fr11\n"
		"fmov.s @r4+,fr12\n"
		"fmov.s @r4+,fr13\n"
		"fmov.s @r4+,fr14\n"
		"fmov.s @r4+,fr15\n"
		"frchg",
		mat
	);
}
#endif // WINCE

/////////////////////////////////////////////////////////////////////////////
//
// Mesh caching
//
/////////////////////////////////////////////////////////////////////////////

#ifdef WINCE
static void	vertexCopy(void *d,void *s,int sz) {
	__asm(
		"fschg\n"
		"mov	#0,r7\n"
		"loopit:\n"
		"fmov.d	@r5+,dr0\n"
		"fmov.d @r5+,dr2\n"
		"fmov.d @r5+,dr4\n"
		"fmov.d @r5+,dr6\n"
		"fmov.d dr0,@r4\n"
		"add	#8,r4\n"
		"fmov.d dr2,@r4\n"
		"add	#8,r4\n"
		"fmov.d dr4,@r4\n"
		"add	#8,r4\n"
		"fmov.d dr6,@r4\n"
		"add	#8,r4\n"
		"add	#32,r7\n"
		"cmp/ge	r6,r7\n"
		"bf	loopit\n"
		"fschg\n"
		"",
		d,s,sz
	);
}

#else
static void	vertexCopy(void *d,void *s,int sz) {
	memcpy(d,s,sz);
}
#endif


static void	clearRenderList() {
	vListCount = 0;
	vPolyCount = 0;
}

static void	flushRenderList() {
	if (useMultiTexture) {
		if ((vListCount > 0) && (vPolyCount > 0)) {
			g3D->polyList((SVertex2*)vList,vListCount,vPolyList,vPolyCount);
			#ifdef WINCE
			loadDCMatrix();
			#endif
		}
	}
	if ((vListCount > 0) && (vPolyCount > 0)) {
		g3D->polyList(vList,vListCount,vPolyList,vPolyCount);
		#ifdef WINCE
		loadDCMatrix();
		#endif
	}
	clearRenderList();
}

static void	addToRenderList(SVertex *v,int vc,unsigned short *pl,int pc) {

	// Multitexture version

	if (useMultiTexture) {
		SVertex2 *vList2 = (SVertex2*)vList;
		if ((vListCount + vc >= maxVertexCount2) || (vPolyCount + pc >= maxPolyCount)) {
			flushRenderList();
		}
		int	i;
		SVertex	*sv = v;
		for (i = 0; i < vc; i++) {
			vList2->x = sv->x;
			vList2->y = sv->y;
			vList2->z = sv->z;
			vList2->x = sv->x;
			vList2->y = sv->y;
			vList2->z = sv->z;
			vList2->u1 = sv->u;
			vList2->v1 = sv->v;
			vList2->u2 = (sv->x - v->x) * (1.0F / 32.0F);
			vList2->v2 = (sv->z - v->z) * (1.0F / 32.0F);
			sv++;
			vList2++;
		}
		register unsigned short	*s = pl;
		register unsigned short	*d = &vPolyList[vPolyCount * 3];
		register unsigned short vlc = vListCount;
		for (i = 0; i < pc; i++) {
			*(d++) = *(s++) + vlc;
			*(d++) = *(s++) + vlc;
			*(d++) = *(s++) + vlc;
		}
		vPolyCount += pc;
		vListCount += vc;
		return;
	}

	// Single texture version

	if ((vListCount + vc >= maxVertexCount) || (vPolyCount + pc >= maxPolyCount)) {
		flushRenderList();
	}
	vertexCopy(&vList[vListCount],v,vc * sizeof(SVertex));
	int	i;
	register unsigned short	*s = pl;
	register unsigned short	*d = &vPolyList[vPolyCount * 3];
	register unsigned short vlc = vListCount;
	for (i = 0; i < pc; i++) {
		*(d++) = *(s++) + vlc;
		*(d++) = *(s++) + vlc;
		*(d++) = *(s++) + vlc;
	}
	vPolyCount += pc;
	vListCount += vc;

}

static void	renderDetailList() {
	if ((vListCount > 0) && (vPolyCount > 0)) {
		g3D->polyList((SD3DLVertex*)vList,vListCount,vPolyList,vPolyCount);
		clearRenderList();
	}
}

static float	kzero = 0.0;
static float	k255 = 255.0;

static void	addToDetailList(SD3DLVertex *s,int vc,unsigned short *fl,int fc,int x,int z) {
	int	i;

	// Check if we overflow

	if ((vListCount + vc >= maxVertexCount) || (vPolyCount + fc >= maxPolyCount)) {
		renderDetailList();
	}

	float	minFade = 64.0F;
	float	maxFade = 32.0F;

//	if ((gView->viewmode == VIEW_RACE) || (gView->viewmode == VIEW_BLIMP) || (playDemoFlag == 3)) {
//		minFade = 6.0F * 32.0F;
//		maxFade = 4.0F * 32.0F;
//	}

	// Copy mesh

	SD3DLVertex *d = (SD3DLVertex*)&vList[vListCount];
	int	orAlpha = 0;
	SD3DLVertex *zv = s;
	for (i = 0; i < vc; i++,s++,d++) {
		d->x = s->x;
		d->y = s->y;
		d->z = s->z;
		d->reserved = 0;
		int	val = 0xff;
//		float	dist = g3D->rotateZ(&s->x) - minFade;
		float	dx = viewTargetX - s->x;
		float	dz = viewTargetZ - s->z;
		float	dist = sqrt(dx * dx + dz * dz) - minFade;
		if (dist > kzero) {
			if (dist >= maxFade) {
				val = 0;
			} else {
				val = (int)((maxFade - dist) * (k255 / maxFade));
			}
		}
		orAlpha |= val;
		d->bgra = (val << 24) | 0xffffff;
		d->spec = 0;
//		d->u = (s->x - xp) * (1.0F / 32.0F);
//		d->v = (s->z - zp) * (1.0F / 32.0F);
		d->u = (s->x - zv->x) * (1.0F / 32.0F);
		d->v = (s->z - zv->z) * (1.0F / 32.0F);
	}
	if (orAlpha == 0) return;

	// Copy values

	{
		register unsigned short	*s = fl;
		register unsigned short	*d = &vPolyList[vPolyCount * 3];
		register unsigned short vlc = vListCount;
		for (i = 0; i < fc; i++) {
			*(d++) = *(s++) + vlc;
			*(d++) = *(s++) + vlc;
			*(d++) = *(s++) + vlc;
		}
	}
	vPolyCount += fc;
	vListCount += vc;

}

static void	clipDetailList(SD3DLVertex *s,int vc,unsigned short *fl,int fc,int x,int z) {
	int	i;

 	float	xp = (float)x * 32.0F;
	float	zp = (float)z * 32.0F;

	// Copy mesh

	SD3DLVertex *d = clipList;
	for (i = 0; i < vc; i++,s++,d++) {
		d->x = s->x;
		d->y = s->y;
		d->z = s->z;
		d->reserved = 0;
		d->bgra = 0xffffffff;
		d->spec = 0;
		d->u = (s->x - xp) * (1.0F / 32.0F);
		d->v = (s->z - zp) * (1.0F / 32.0F);
	}

	// Render mesh immediately

	g3D->enableClipping();
	g3D->polyList(clipList,vc,fl,fc);
	g3D->disableClipping();

}

static void	clearClipList() {
#ifdef WINCE
	clipListCount = 0;
	clipPolyCount = 0;
#endif // WINCE
}

static void	renderClipList() {
#ifdef WINCE
	if ((clipListCount > 0) && (clipPolyCount > 0)) {
		g3D->enableClipping();
		g3D->polyList((SVertex*)clipList,clipListCount,clipPolyList,clipPolyCount);
		g3D->disableClipping();
		clearClipList();
		loadDCMatrix();
	}
#endif // WINCE
}

static void	addToClipList(SVertex *v,int vc,unsigned short *pl,int pc) {
#ifdef WINCE
	if ((clipListCount + vc >= maxVertexCount) || (clipPolyCount + pc >= maxPolyCount)) {
		renderClipList();
	}
	vertexCopy(&clipList[clipListCount],v,vc * sizeof(SVertex));
	int	i;
	register unsigned short	*s = pl;
	register unsigned short	*d = &clipPolyList[clipPolyCount * 3];
	register unsigned short vlc = clipListCount;
	for (i = 0; i < pc; i++) {
		*(d++) = *(s++) + vlc;
		*(d++) = *(s++) + vlc;
		*(d++) = *(s++) + vlc;
	}
	clipPolyCount += pc;
	clipListCount += vc;
#endif // WINCE
};


/////////////////////////////////////////////////////////////////////////////
//
// Cheesy back plane clipping code
//
/////////////////////////////////////////////////////////////////////////////

/*

	backPlaneClip - Clip line to back plane

*/

static void	backPlaneClip(SVertex &p1,SVertex &p2,SVertex &r) {
	float	t,dot;

	// Clip from p1 to p2

	dot = userA * (p2.x - p1.x) + userB * (p2.y - p1.y) + userC * (p2.z - p1.z);
	if (dot == 0.0F) GTFO("Bad clip!");
	t = userD + userA * p1.x + userB * p1.y + userC * p1.z;
	t = - t / dot;

	// Compute intersection point

	r.x = p1.x + t * (p2.x - p1.x);
	r.y = p1.y + t * (p2.y - p1.y);
	r.z = p1.z + t * (p2.z - p1.z);
	r.nx = p1.nx + t * (p2.nx - p1.nx);
	r.ny = p1.ny + t * (p2.ny - p1.ny);
	r.nz = p1.nz + t * (p2.nz - p1.nz);
	r.u = p1.u + t * (p2.u - p1.u);
	r.v = p1.v + t * (p2.v - p1.v);

}


/*

	backClipPoly - Clip polygon to back plane

*/

static void	backClipPoly(SVertex *inList,int inCount,SVertex *outList,int &outCount) {
	int	i,j;
	int	code;
	SVertex *p1,*p2;
	outCount = 0;
	for (i = 0; i < inCount; i++) {
		j = i + 1;
		if (j == inCount) j = 0;
		p1 = &inList[i];
		p2 = &inList[j];
		code = 0;
		if (userA * p1->x + userB * p1->y + userC * p1->z + userD > 0) {
			code |= 1;
		}
		if (userA * p2->x + userB * p2->y + userC * p2->z + userD > 0) {
			code |= 2;
		}
		switch(code) {
			case 0 :
				// Both on screen
				outList[outCount] = *p1;
				outCount++;
				break;
			case 1 :
				// Start off screen
				backPlaneClip(*p2,*p1,outList[outCount]);
				outCount++;
				break;
			case 2 :
				// End off screen
				outList[outCount] = *p1;
				outCount++;
				backPlaneClip(*p1,*p2,outList[outCount]);
				outCount++;
				break;
			case 3 :
				// Both off screen
				break;
		}
	}
}


/*

	addToBackClip - Back clip a polygon list

*/

static void	addToBackClip(SVertex *vl,int vc,unsigned short *pl,int pc) {
	int	i,j;

	// Clip each polygon to the plane

	int	outVCount = 0;
	int	outPCount = 0;

	for (i = 0; i < pc; i++) {
		SVertex inList[3];
		for (j = 0; j < 3; j++) {
			SVertex *s = &vl[pl[i * 3 + j]];
			SVertex *d = &inList[j];
			d->x = s->x;
			d->y = s->y;
			d->z = s->z;
			d->nx = s->nx;
			d->ny = s->ny;
			d->nz = s->nz;
			d->u = s->u;
			d->v = s->v;
		}
		int	cnt = 0;
		backClipPoly(inList,3,&outVList[outVCount],cnt);
		if (cnt > 2) {
			for (j = 0; j < cnt - 2; j++) {
				outPList[outPCount + 0] = outVCount + 0;
				outPList[outPCount + 1] = outVCount + 1 + j;
				outPList[outPCount + 2] = outVCount + 2 + j;
				outPCount += 3;
			}
			outVCount += cnt;
		}
	}
	outPCount /= 3;

	// Add to render list normally

	if ((outPCount >= 1) && (outVCount >= 3)) {
		addToRenderList(outVList,outVCount,outPList,outPCount);
	}

}

#ifdef WINCE
static void	rotateZ(float *vec,float *zout) {
	__asm(
		"fmov.s	@r4+,fr0\n"
		"fmov.s	@r4+,fr1\n"
		"fmov.s	@r4+,fr2\n"
		"fldi1	fr3\n"
		"ftrv	xmtrx,fv0\n"
		"fmov.s fr2,@r5\n",
		vec,
		zout
	);
}
#endif

static void	backClipCheck(SVertex *v,int vc,unsigned short *pl,int pc) {
	int	i;

#ifndef WINCE
	if (gGround->getVisibility() <= 20) {
		for (i = 0; i < vc; i++) {
			if (g3D->rotateZ(&v[i].x) >= fogMax) {
				addToBackClip(v,vc,pl,pc);
				return;
			}
		}
	}
#else
	SVertex	*v2 = v;
	for (i = 0; i < vc; i++,v2++) {
		float	z;
		rotateZ(&v2->x,&z);
		if (z >= fogMax) {
			addToBackClip(v,vc,pl,pc);
			return;
		}
		if (z <= 1.0F) {
			addToClipList(v,vc,pl,pc);
			return;
		}
	}
#endif

//	// Make sure we have 4 verticies
//	
//	if (vc != 4) {
//		addToRenderList(v,vc,pl,pc);
//		return;
//	}
//
//	// Check for clipping to back plane
//
//	if (g3D->rotateZ(&v[0].x) >= fogMax) {
//		addToBackClip(v,vc,pl,pc);
//		return;
//	}
//
//	if (g3D->rotateZ(&v[1].x) >= fogMax) {
//		addToBackClip(v,vc,pl,pc);
//		return;
//	}
//	
//	if (g3D->rotateZ(&v[2].x) >= fogMax) {
//		addToBackClip(v,vc,pl,pc);
//		return;
//	}
//	
//	if (g3D->rotateZ(&v[3].x) >= fogMax) {
//		addToBackClip(v,vc,pl,pc);
//		return;
//	}

	// Not back clipped

	addToRenderList(v,vc,pl,pc);

}


/////////////////////////////////////////////////////////////////////////////
//
// Useful code
//
/////////////////////////////////////////////////////////////////////////////

static int	eopen(CInStreamFile &f,char *dir,char *name,char *ext) {
	char	text[80];
	strcpy(text,name);
	char	*p;
	p = strchr(text,'.');
	if (p == 0) {
		GTFO("eopen - ext not found!");
	}
	strcpy(p + 1,ext);
	return(f.open(dir,text));
}

static void	eopen(COutStreamFile &f,char *dir,char *name,char *ext) {
	char	text[80];
	strcpy(text,name);
	char	*p;
	p = strchr(text,'.');
	if (p == 0) {
		GTFO("eopen - ext not found!");
	}
	strcpy(p + 1,ext);
	if (!f.open(dir,text,"wb")) {
		GTFO("eopen - Cannot open file");
	}
}

static int	esize(char *dir,char *name,char *ext) {
	char	text[80];
	strcpy(text,name);
	char	*p;
	p = strchr(text,'.');
	if (p == 0) {
		GTFO("esize - ext not found!");
	}
	strcpy(p + 1,ext);
	return(dosFileLength(dir,text));
}

/////////////////////////////////////////////////////////////////////////////
//
// CGround class
//
/////////////////////////////////////////////////////////////////////////////

CGround::CGround(int x,int z) {
	maxGroundX = x;
	maxGroundZ = z;
	minGroundVisXZ = 10;
	maxGroundVisXZ = 40;
	groundVisX = 20;
	groundVisZ = 20;
	groundVisXZSquared = groundVisX * groundVisZ;
	groundXZ = 32;
	groundY = 8;
	fGroundXZ = 32.0;
	fGroundY = 8.0 / 256.0;
	maskX = x - 1;
	maskZ = z - 1;
	groundArray = 0;
	textureList = 0;
	minDetailSwitch = 0;
//	medDetailRadius = 10;
//	maxDetailRadius = 5;
	medDetailRadius = 8;
	maxDetailRadius = 4;
#ifdef LEVEL_EDITOR
	tileOutlineLevel = 0;
	tileOutlineColor = STATIC_LHT_BLK;
#endif
	vList = 0;
	vertexCacheAlloc = 0;
	memset(vertexCache,0,sizeof(vertexCache));
}

CGround::~CGround() {
}


/*

	CGround::init - Initialize ground system

*/

unsigned char	*bigMemoryBlock = 0;

unsigned char	*gReusableMemoryBlock = 0;
int	gReusableMemorySize;

static float fRand(float min, float max) {
	return min + (rand() * (max - min) * (1.0F / (float)RAND_MAX));
}

void	CGround::init() {

	// Allocate memory for ground array

	groundArray = (groundStruct*)malloc(maxGroundX * maxGroundZ * sizeof(groundStruct));
	if (groundArray == 0) GTFO("CGround::init - Out of memory");
	memset(groundArray,0,maxGroundX * maxGroundZ * sizeof(groundStruct));

	// Set pointer to global texture list object

	textureList = gTextureList;

	// Setup blending splines for intermediate tiles

	s25.setParameter(0.25);
	s50.setParameter(0.50);
	s75.setParameter(0.75);

	// Allocate 32-byte alligned vertex array

	vList = (SVertex*)g3D->alloc32(maxVertexCount);
	clipList = (SD3DLVertex*)g3D->alloc32(maxVertexCount);
	wList = (SD3DLVertex*)g3D->alloc32(25);
	outVList = (SVertex*)g3D->alloc32(100);

	// Allocate vertex caches

	vertexCacheAlloc = (SVertex*)g3D->alloc32(25 * cacheSize * cacheSize);

	int	i;
	for (i = 0; i < cacheSize * cacheSize; i++) {
		vertexCache[i] = vertexCacheAlloc + 25 * i;
		vertexCacheTag[i] = -1;
		vegCacheTag[i] = -1;
	}

	//!KLUDGE! Save pointer to ground array so we can use it

	bigMemoryBlock = (unsigned char*)groundArray;

	//!BIGGER KLUDGE! Save pointer after a dummy frame buffer to reuse

	gReusableMemoryBlock = bigMemoryBlock + 640 * 480 * 2;
	gReusableMemorySize = 256 * 256 * sizeof(groundStruct) - 640 * 480 * 2;

	// Save random number generator

	int	t = rand();

	// Init vegitable array

	int	x,z;
	srand(873);
	for (i = 0; i < kMaxScrub; i++) {
		for (z = 0; z < kVegRepeat; z++) {
			for (x = 0; x < kVegRepeat; x++) {
				vegRandX[z][x][i] = fRand(0.0F,32.0F);
				vegRandZ[z][x][i] = fRand(0.0F,32.0F);
				vegRandSize[z][x][i] = fRand(0.5,1.5);
				vegRandType[z][x][i] = rand() & 3;
			}
		}
	}

	// Restore random number generator

	srand(t);

	// Reset water system

	resetWater();

}

/*

	CGround::kill - Free ground system

*/

void	CGround::kill() {

	// Free up ground memory

	free(groundArray);
	groundArray = 0;

	// Just reset pointer to our texture list

	textureList = 0;

	// Free up vertex array

	g3D->free32(vList);
	vList = 0;
	g3D->free32(clipList);
	clipList = 0;
	g3D->free32(wList);
	wList = 0;
	g3D->free32(outVList);
	outVList = 0;

	// Free up vertex caches

	if (vertexCacheAlloc != NULL) {
		g3D->free32(vertexCacheAlloc);
		vertexCacheAlloc = NULL;
	}

	int	i;
	for (i = 0; i < cacheSize * cacheSize; i++) {
		vertexCache[i] = 0;
	}

}

/*

	CGround::loadTextures - Load all ground textures

*/

static unsigned int	colorMe(unsigned int bgra,int val) {
	int	b,g,r;
	b = bgra & 0xff;
	g = (bgra >> 8) & 0xff;
	r = (bgra >> 16) & 0xff;
	b = b * val / 256;
	g = g * val / 256;
	r = r * val / 256;
	return(b | (g << 8) | (r << 16) | 0xff000000);
}

#define _TWIDDLEADR(COORD)      ((COORD & 1)             | ((COORD >> 1) & 1) << 2   |  \
                                ((COORD >> 2) & 1) << 4  | ((COORD >> 3) & 1) << 6   |  \
                                ((COORD >> 4) & 1) << 8  | ((COORD >> 5) & 1) << 10  |  \
                                ((COORD >> 6) & 1) << 12 | ((COORD >> 7) & 1) << 14  |  \
                                ((COORD >> 8) & 1) << 16 | ((COORD >> 9) & 1) << 18)

#define TwiddledOffset(X, Y)    ((_TWIDDLEADR(X) << 1) | _TWIDDLEADR(Y))

void	CGround::loadTextures() {
	int	i;
	textureList->cache();
	if (grassTexture.name[0] != 0) {
		g3D->texture(&grassTexture);
	}
	if (waterHeight != 0) {
		#ifndef WINCE
		for (i = 0; i < MAX_WATER_TEXTURE; i++) {
			g3D->texture(&waterTexture[i]);
		}
		// Make WATER.DC file for Dreamcast
		if (gMakeDCFiles) {
			FILE	*f;
			f = dopen("","water.dc","wb");
			int	APIsave = APImode;
			APImode = 0;
			unsigned short *buffer = (unsigned short*)malloc(64 * 64 * 2);
			if (buffer == 0) GTFO("Can't write water.dc");
			for (i = 0; i < MAX_WATER_TEXTURE; i++) {
				g3D->texture(&waterTexture[i]);
				int	x,y;
				for (y = 0; y < 128; y += 2) {
					unsigned char *s = texture_base + y * 128;
					unsigned char *o = opacity_base + y * 128;
					for (x = 0; x < 128; x += 2) {
						unsigned short *d = buffer + TwiddledOffset(x / 2,y / 2);
						unsigned int	p1,p2,p3,p4;
						p1 = textureTable32[s[0]] | ((unsigned int)o[0] << 24);
						p2 = textureTable32[s[1]] | ((unsigned int)o[1] << 24);
						p3 = textureTable32[s[128]] | ((unsigned int)o[128] << 24);
						p4 = textureTable32[s[129]] | ((unsigned int)o[129] << 24);
						p1 = ((p1 & 0xfefefefe) >> 1) + ((p2 & 0xfefefefe) >> 1);
						p2 = ((p3 & 0xfefefefe) >> 1) + ((p4 & 0xfefefefe) >> 1);
						p1 = ((p1 & 0xfefefefe) >> 1) + ((p2 & 0xfefefefe) >> 1);
						unsigned int	r,g,b,a;
						a = p1 >> 28;
						r = (p1 & 0xff0000) >> 20;
						g = (p1 & 0xff00) >> 12;
						b = (p1 & 0xff) >> 4;
						*d = (a << 12) | (r << 8) | (g << 4) | b;
						s += 2;
						o += 2;
					}
				}
				fwrite(buffer,64 * 2 * 64,1,f);
			}
			fclose(f);
			free(buffer);
			APImode = APIsave;
		}
		#else
		CInStreamFile f;
		if (!f.open("","water.dc")) {
			for (i = 0; i < MAX_WATER_TEXTURE; i++) {
				g3D->texture(&waterTexture[i]);
			}
		} else {
			for (i = 0; i < MAX_WATER_TEXTURE; i++) {
				g3D->memoryTexture(&waterTexture[i],128,0);
				APIlockTexture(&waterTexture[i]);
				f.read(rowTable[0],64 * 2 * 64);
				APIunlockTexture();
			}
			f.close();
		}
		#endif
	}
	if (detailTexture.name[0] != 0) {
		texture(&detailTexture);
	}
//#ifdef LEVEL_EDITOR
//
//	// Make 512x512 texture of whole map
//
//	int	x,z;
//	unsigned int	*map = (unsigned int*)malloc(512 * 512 * sizeof(int));
//	if (map == 0) GTFO("CGround::load - Out of mem creating 512x512 map");
//	for (z = 0; z < 256; z++) {
//		unsigned int *dest = map + 512 * z * 2;
//		for (x = 0; x < 256; x++) {
//			int	i;
//			groundStruct *g = &groundArray[z * 256 + x];
//			i = g->texture & 0xfff;
//			int	dy = g->y[0][0] - g->y[2][2];
//			int	clr = 128 + dy / 4;
//			if (clr > 255) clr = 255;
//			if (clr < 0) clr = 0;
//			unsigned int	*src = textureList->getShrunkColors(i);
//			dest[0] = colorMe(src[2],clr);
//			dest[1] = colorMe(src[3],clr);
//			dest[512] = colorMe(src[0],clr);
//			dest[513] = colorMe(src[1],clr);
//			dest += 2;
//		}
//	}
//
//	//!TEST! Dump to HD
//
//	FILE	*f;
//	char	name[256];
//	sprintf(name,"%s.raw",groundName);
//	f = dopen("art",name,"wb");
//	if (f == 0) GTFO("Can't write %s",groundName);
//	fwrite(map,512 * 4,512,f);
//	fclose(f);
//
//	free(map);
//
//#endif

}

/*

	CGround::setVisibility - Set number of visible tiles

*/

void	CGround::setVisibility(int v) {
	if (v < minGroundVisXZ) v = minGroundVisXZ;
	if (v > maxGroundVisXZ) v = maxGroundVisXZ;
	groundVisX = groundVisZ = v;
	groundVisXZSquared = groundVisX * groundVisZ;
	meshStride = groundVisZ * 2 + 2;
}

/*

	CGround::setMinDetailSwitch - Set switch for toggling spline mesh

*/

void	CGround::setMinDetailSwitch(int s) {
	minDetailSwitch = s & 1;
}

/*

	CGround::setMedDetailRadius - Set spline mesh medium detail radius

*/

void	CGround::setMedDetailRadius(int r) {
	if (r < 1)                   r = 1;
	if (r > maxGroundVisXZ)      r = maxGroundVisXZ;
	if (r < maxDetailRadius + 1) r = maxDetailRadius + 1;
	medDetailRadius = r;
}

/*

	CGround::setMaxDetailRadius - Set spline mesh maximum detail radius

*/

void	CGround::setMaxDetailRadius(int r) {
	if (r < 1)                   r = 1;
	if (r > maxGroundVisXZ)      r = maxGroundVisXZ;
	if (r > medDetailRadius - 1) r = medDetailRadius - 1;
	maxDetailRadius = r;
}

/*

	CGround::setDetailTexture - Set ground detail texture

*/

void	CGround::setDetailTexture(const char *name) {
	//!KLUDGE! Slam texture on short artic
	if (stricmp(gSit->levelBaseName,"shtartc") == 0) {
		strcpy(detailTexture.name,"det7.raw");
		return;
	}
	if (name == 0) GTFO("CGround::setDetailTexture - Null texture name pointer");
	if (name[0] == 0 && gSit->fileVersion > 2) {
		//!KLUDGE! - Until Dave sets a detail texture for all the tracks
		strcpy(detailTexture.name,"DETAIL.RAW");
		return;
	}
	strcpy(detailTexture.name,name);
}

/*

	CGround::setScrubTexture - Set ground scrub texture

*/

void	CGround::setScrubTexture(const char *name) {
	if (name == 0) GTFO("CGround::setScrubTexture - Null texture name pointer");
	if (name[0] == 0 && gSit->fileVersion > 2) {
		//!KLUDGE! - Until Dave sets a scrub texture for all the tracks
		strcpy(grassTexture.name,"MGRASS1.RAW");
		return;
	}
	strcpy(grassTexture.name,name);
}

/*

	CGround::splineRange - Spline a range of tiles

	NOTE: Input can be off grid - all coordinates will be wrapped

*/

static int	clampY(int y) {
	if (y < 0) y = 0;
	else if (y > MAX_ALT * ALT_SCALE) y = MAX_ALT * ALT_SCALE;
	return y;
}

void	CGround::splineRange(int x1,int z1,int x2,int z2) {
	int	x,z;

	// Blend edge altitudes on horizontal and vertical

	for (z = z1; z <= z2; z++) {
		for (x = x1; x <= x2; x++) {
			groundStruct	*g0,*g1,*g2,*g3;

			// Blend horizontal edges

			g0 = &gndArray(z,x - 1);
			g1 = &gndArray(z,x);
			g2 = &gndArray(z,x + 1);
			g3 = &gndArray(z,x + 2);

			g1->y[0][1] = clampY(s25.scalar(g0->y[0][0],g1->y[0][0],g2->y[0][0],g3->y[0][0]));
			g1->y[0][2] = clampY(s50.scalar(g0->y[0][0],g1->y[0][0],g2->y[0][0],g3->y[0][0]));
			g1->y[0][3] = clampY(s75.scalar(g0->y[0][0],g1->y[0][0],g2->y[0][0],g3->y[0][0]));

			// Blend vertical edges

			g0 = &gndArray(z - 1,x);
			g1 = &gndArray(z,x);
			g2 = &gndArray(z + 1,x);
			g3 = &gndArray(z + 2,x);

			g1->y[1][0] = clampY(s25.scalar(g0->y[0][0],g1->y[0][0],g2->y[0][0],g3->y[0][0]));
			g1->y[2][0] = clampY(s50.scalar(g0->y[0][0],g1->y[0][0],g2->y[0][0],g3->y[0][0]));
			g1->y[3][0] = clampY(s75.scalar(g0->y[0][0],g1->y[0][0],g2->y[0][0],g3->y[0][0]));

		}

	}

	// Blend middle of tiles

	for (z = z1; z <= z2; z++) {
		for (x = x1; x <= x2; x++) {
			groundStruct	*g0,*g1,*g2,*g3;

			// Blend 1,1 and 1,2 and 2,1 and 2,2

			g0 = &gndArray(z,x - 1);
			g1 = &gndArray(z,x);
			g2 = &gndArray(z,x + 1);
			g3 = &gndArray(z,x + 2);

			g1->y[1][1] = clampY(s25.scalar(g0->y[1][0],g1->y[1][0],g2->y[1][0],g3->y[1][0]));
			g1->y[1][2] = clampY(s50.scalar(g0->y[1][0],g1->y[1][0],g2->y[1][0],g3->y[1][0]));
			g1->y[1][3] = clampY(s75.scalar(g0->y[1][0],g1->y[1][0],g2->y[1][0],g3->y[1][0]));

			g1->y[2][1] = clampY(s25.scalar(g0->y[2][0],g1->y[2][0],g2->y[2][0],g3->y[2][0]));
			g1->y[2][2] = clampY(s50.scalar(g0->y[2][0],g1->y[2][0],g2->y[2][0],g3->y[2][0]));
			g1->y[2][3] = clampY(s75.scalar(g0->y[2][0],g1->y[2][0],g2->y[2][0],g3->y[2][0]));

			g1->y[3][1] = clampY(s25.scalar(g0->y[3][0],g1->y[3][0],g2->y[3][0],g3->y[3][0]));
			g1->y[3][2] = clampY(s50.scalar(g0->y[3][0],g1->y[3][0],g2->y[3][0],g3->y[3][0]));
			g1->y[3][3] = clampY(s75.scalar(g0->y[3][0],g1->y[3][0],g2->y[3][0],g3->y[3][0]));

		}

	}

}

/*

	CGround::flattenTile - Fallten this tile (interpolate interior altitude values from tile corners)

*/

void	CGround::flattenTile(int x,int z) {

	// Compute light off of tile corner points

	int y0 = groundArrayY0(z,x);
	int y1 = groundArrayY0(z,x + 1);
	int y2 = groundArrayY0(z + 1,x + 1);
	int y3 = groundArrayY0(z + 1,x);

	// Shade tile interior points

	if ((x & 1) == (z & 1)) {
		flattenTile1(x,z,y0,y1,y2,y3);
	} else {
		flattenTile2(x,z,y0,y1,y2,y3);
	}

}

/*

	CGround::flattenTile1 - Create interior point altitude values on a tile 
	                        in which the the LL and UR corners are shared

*/

void	CGround::flattenTile1(int x,int z,int y0,int y1,int y2,int y3) {
	int	x1, z1, y;

	int dxu = (y2 - y3) / 4;
	int dzu = (y0 - y3) / 4;
	int dxl = (y0 - y1) / 4;
	int dzl = (y2 - y1) / 4;

	for (z1 = 0; z1 < 4; z1++) {
		for (x1 = 0; x1 < 4; x1++) {
			if (z1 > x1) {
				// upper triangle
				y = y3 + x1 * dxu + (4 - z1) * dzu;
			} else {
				// lower triangle
				y = y1 + (4 - x1) * dxl + z1 * dzl;
			}
			// Shove into vertex
			groundArrayY(z,x,z1,x1) = clampY(y);
		}
	}

}

/*

	CGround::flattenTile2 - Create interior point altitude values on a tile 
	                        in which the the UL and LR corners are shared

*/

void	CGround::flattenTile2(int x,int z,int y0,int y1,int y2,int y3) {
	int	x1, z1, y;

	int dxu = (y3 - y2) / 4;
	int dzu = (y1 - y2) / 4;
	int dxl = (y1 - y0) / 4;
	int dzl = (y3 - y0) / 4;

	for (z1 = 0; z1 < 4; z1++) {
		for (x1 = 0; x1 < 4; x1++) {
			if (z1 > 4 - x1) {
				// upper triangle
				y = y2 + (4 - x1) * dxu + (4 - z1) * dzu;
			} else {
				// lower triangle
				y = y0 + x1 * dxl + z1 * dzl;
			}
			// Shove into vertex
			groundArrayY(z,x,z1,x1) = clampY(y);
		}
	}

}

/*

	CGround::flattenRange - Flatten a range of tiles

	NOTE: Input can be off grid - all coordinates will be wrapped

*/

void	CGround::flattenRange(int x1,int z1,int x2,int z2) {
	int	x,z;

	// Run through each tile and flatten it

	for (z = z1; z <= z2; z++) {
		for (x = x1; x <= x2; x++) {
			flattenTile(x,z);
		}
	}

}

/*

	CGround::splineAll - Spline the entire terrain

*/

void	CGround::splineAll() {
	if (gSit->fileVersion < 3) {  // MTM/MTM2
		flattenRange(0,0,maxGroundX - 1,maxGroundZ - 1);
	} else {
		splineRange(0,0,maxGroundX - 1,maxGroundZ - 1);
	}
}

/*

	CGround::rayWorldIntersection - Check if a ray intersects the world

*/

int	CGround::rayWorldIntersection(CVector *p1, CVector *p2) {
	int	t;
	int	c;

	CVector	p;
	CVector	delta;

	float	yg;

	int	l;

	p.x = p1->x;
	p.y = p1->y;
	p.z = p1->z;

	delta.x = p2->x - p.x;
	delta.y = 0;
	delta.z = p2->z - p.z;

	// Compute a length to travel so we hit each time

	// Use the ground width divided by two for this - this is synonimous
	// with the nyquest frequency - sampling at twice the max required
	// frequency rate

	l = (int)(delta.length() / 4.0F);

	// If the segment is a single point then nothing can intersect with it.
	// This avoids a divide by zero error later if it is zero.

	if (l == 0) return 0;

	delta.y = p2->y - p.y;

	delta.x /= (float)l;
	delta.y /= (float)l;
	delta.z /= (float)l;

	for (t = 0; t < l - 1; t++) {
		p.x += delta.x;
		p.y += delta.y;
		p.z += delta.z;
		yg = fgroundHeight(p);
		if (p.y < yg) return(1);
	}

	return(0);

}

int	CGround::rayWorldIntersection(point *p1,point *p2) {
	int	t;
	int	c;

	point	p;
	point	delta;

	int	yg;

	int	l;

	p.x = p1->x;
	p.y = p1->y;
	p.z = p1->z;

	delta.x = p2->x - p.x;
	delta.y = 0;
	delta.z = p2->z - p.z;

	// Compute a length to travel so we hit each time

	// Use the ground width divided by two for this - this is synonimous
	// with the nyquest frequency - sampling at twice the max required
	// frequency rate

	l = vectorLength(&delta) / (groundXZ * 32);	// 8 to 1

	// If the segment is a single point then nothing can intersect with it.
	// This avoids a divide by zero error later if it is zero.

	if (l == 0) return 0;

	delta.y = p2->y - p.y;

	delta.x /= l;
	delta.y /= l;
	delta.z /= l;

	for (t = 0; t < l - 1; t++) {
		p.x += delta.x;
		p.y += delta.y;
		p.z += delta.z;
		yg = groundHeight(p.z,p.x);
		if (p.y < yg) return(1);
	}

	return(0);

}

/*

	CGround::rayWorldIntersectionPos - Find where a ray intersects the world

*/

CVector	CGround::rayWorldIntersectionPos(CVector *p1, CVector *p2) {
	point pnt1, pnt2;
	p1->cvtToPoint(&pnt1);
	p2->cvtToPoint(&pnt2);
	point p = rayWorldIntersectionPos(&pnt1,&pnt2);
	CVector v;
	v.cvtFromPoint(&p);
	return v;
}

point	CGround::rayWorldIntersectionPos(point *p1, point *p2) {
	int	l, t, yg;
	point	p, delta;

	p.x = p1->x;
	p.y = p1->y;
	p.z = p1->z;

	delta.x = p2->x - p.x;
	delta.y = p2->y - p.y;
	delta.z = p2->z - p.z;

	// Compute a length to travel so we hit each time

	// Use the ground width divided by two for this - this is synonymous 
	// with the nyquist frequency - sampling at twice the max required 
	// frequency rate

	l = vectorLength(&delta) / (groundXZ * 32);	// 8 to 1

	// If the segment is a single point then nothing can intersect with it.
	// This avoids a divide by zero error later if it is zero

	if (l == 0) {
		p.x = p.y = p.z = 0;
		return p;
	}

	delta.x /= l;
	delta.y /= l;
	delta.z /= l;

	for (t = 0; t < l - 1; t++) {
		p.x += delta.x;
		p.y += delta.y;
		p.z += delta.z;
		yg = groundHeight(p.z,p.x);
		if (p.y < yg) return(p);
	}

	p.x = p.y = p.z = 0;

	return(p);

}


/*

	CGround::raytrace - Check if any point is in shade

*/

#ifdef LEVEL_EDITOR

void	CGround::raytrace() {

	// Ask user if they want to do this

//	if (!gEd->yesNo("Raytrace the ground for rough shadows?")) {
//		return;
//	}

	// Raytrace

	gEd->openPercentageWindow("Ray tracing...");

	int	x,z;
	CVector	sun = gWeather->getLightVector();
	memset(rayData,0,sizeof(rayData));
	for (z = 0; z < 1024; z++) {
		CVector	loc;
		loc.x = 0.0;
		loc.z = (float)z * 8.0;
		for (x = 0; x < 1024; x++) {
			// Get starting height of ground
			loc.y = fgroundHeight(loc);
			// Trace back to sun
			CVector spos = loc - sun * 200.0;
			// Check if something hits it
			if (rayWorldIntersection(&loc,&spos)) {
				int	pos = z * 1024 + x;
				int	bit = pos & 7;
				rayData[pos / 8] |= bitTable[bit];
			}
			loc.x += 8.0;
		}
//		if ((z & 0xf) == 0) {
//			clear();
//			char	text[256];
//			sprintf(text,"Raytracing row %d of 1024",z);
//			outtext(text,0,0);
//			toggle();
//		}
		if ((z & 0xf) == 0) gEd->updatePercentageWindow(z,1024);
	}

	gEd->closeWindow();

}

#endif // LEVEL_EDITOR

/*

	CGround::load - Load up saved ground from disk

*/

void	CGround::load(char *name) {
	CInStreamFile	f;
	int	i,x,z;
	int	replaced;

	// Allocate temporary memory

	unsigned short	*rawData = (unsigned short*)malloc(maxGroundX * maxGroundZ * 2);
	if (rawData == 0) GTFO("CGround::load - Out of temp memory");

	// Load up altitude file

	if (!eopen(f,"data",name,"raw")) {
		GTFO("CGround::load - Can't open raw file");
	}
	if (esize("data",name,"raw") == maxGroundX * maxGroundZ * 2) {
		f.read(rawData,maxGroundX * maxGroundZ * 2);
		unsigned short	*ptr = rawData;
		for (z = 0; z < maxGroundZ; z++) {
			for (x = 0; x < maxGroundX; x++) {
				unsigned short s = *ptr; FixBytes(s);
				groundArrayY0(z,x) = s;
				ptr++;
			}
		}
	} else {
		for (z = 0; z < maxGroundZ; z++) {
			for (x = 0; x < maxGroundX; x++) {
				groundArrayY0(z,x) = f.getChar() * 2 * ALT_SCALE;
			}
		}
	}
	f.close();

	// Load up texture list

//	textureList->load(name);
	char	listName[256];
	::splitFilename(name,0,0,listName,0);
	strcat(listName,".tex");
	textureList->load(listName);

	// Load up texture file

	if (!eopen(f,"data",name,"clr")) {
		GTFO("CGround::load - Can't open clr file");
	}
	f.read(rawData,maxGroundX * maxGroundZ * 2);
	f.close();

	i = 0;
	replaced = 0;
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			unsigned short index;
			unsigned short testIndex;
			index = rawData[i++];
			FixBytes(index);
			// Mask off any rotation bits
			testIndex = index & 0xfff;
			if (gSit->fileVersion >= 3) {
				index &= 0xfff;
			}
			// Make sure index is valid
			if (testIndex >= textureList->getCount()) {
				// Set this texture to an obvious replacement
				static int pinkIndex = 0;
				#ifdef LEVEL_EDITOR
					// !KLUDGE! - @AB 12.3.99 - Find a cleaner solution for non-editor build
					if (replaced == 0) pinkIndex = textureList->addTextureSelection("pink.raw");
				#endif
				index = pinkIndex;
				replaced++;
			}
			groundArrayTexture(z,x) = index;
		}
	}
	if (replaced != 0) {
		gEd->error("%d invalid ground indices detected and replaced",replaced);
	}

	// Load up shadow texture file

	int useGroundShadows = 1;
	weatherType w = gWeather->getWeather();
	todType t = gWeather->getTime();
	if (w == WEATHER_DENSE_FOG || w == WEATHER_RAIN || t == TOD_NIGHT || t == TOD_PITCH_BLACK) {
		if (gEditor->off()) useGroundShadows = 0;
	}

	if (groundShadowFlag && useGroundShadows) {
		char text[80];
		strcpy(text,name);
		char *p = strchr(text,'.');
		if (p) strcpy(p,".sdw");
		if (eopen(f,"data",name,"sdw")) {
			f.read(rawData,maxGroundX * maxGroundZ * 2);
			f.close();

			i = 0;
			replaced = 0;
			for (z = 0; z < maxGroundZ; z++) {
				for (x = 0; x < maxGroundX; x++) {
					unsigned short index;
					index = rawData[i++];
					FixBytes(index);
					// Make sure index is valid
					if (index >= textureList->getCount() && 
				    	index != NO_GROUND_SHADOW && 
				    	index != FULL_GROUND_SHADOW) {
						index = NO_GROUND_SHADOW;
						replaced++;
					}
					groundArrayShadowTexture(z,x) = index;
				}
			}
			if (replaced != 0) {
				gEd->error("%d invalid ground shadow indices detected and removed",replaced);
			}
		} else {
			for (z = 0; z < maxGroundZ; z++) {
				for (x = 0; x < maxGroundX; x++) {
					groundArrayShadowTexture(z,x) = NO_GROUND_SHADOW;
				}
			}
		}
	} else {
		for (z = 0; z < maxGroundZ; z++) {
			for (x = 0; x < maxGroundX; x++) {
				groundArrayShadowTexture(z,x) = NO_GROUND_SHADOW;
			}
		}
	}

	// Free up temporary memory

	free(rawData);

	// Spline the whole track

	splineAll();

	// Invalidate the mesh caches

	memset(vertexCacheTag,0xff,sizeof(vertexCacheTag));
	memset(vegCacheTag,0xff,sizeof(vegCacheTag));

	// Make sure floating waterHeight gets updated

	fWaterHeight = (float)waterHeight / 256.0;

#ifndef WINCE

	// Load raytrace data

	char	base[256];
	splitFilename(name,0,0,base,0);
	strcat(base,".rtd");
	if (!f.open("data",base)) {
		memset(rayData,0,sizeof(rayData));
	} else {
		f.read(rayData,sizeof(rayData));
		f.close();
	}

#endif

//	//!KLUDGE! Change water color for various levels.   This needs to go
//	//	   into the level file or somewhere external
//
//	char	baseName[256];
//	splitFilename(name,0,0,baseName,0);
//	if (stricmp(baseName,"jyard") == 0) {
//		waterOpacity = 0xc000;
//		waterR = 0x7f * 256;
//		waterG = 0x60 * 256;
//		waterB = 0x47 * 256;
//	} else {
//		waterOpacity = 0xe000;
//		waterR = 0xff * 256;
//		waterG = 0xff * 256;
//		waterB = 0xff * 256;
//	}

//	//!TEST! Save out filename
//
//	splitFilename(name,0,0,groundName,0);

//	// Fill in controlPointArray
//
//	for (z = 0; z < 256; z++) {
//		for (x = 0; x < 256; x++) {
//			controlPointArray[z][x] = (float)groundArray[z * 256 + x].y[0][0] * fGroundY;
//		}
//	}

}

#ifdef LEVEL_EDITOR

/*

	CGround::save - Save ground system

*/

void	CGround::save(char *name) {
	COutStreamFile f;
	int	x,z;

	// Save altitude file

	eopen(f,"data",name,"raw");
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			f.write(&groundArrayY0(z,x),sizeof(short));
		}
	}
	f.close();

	// Save texture file

	eopen(f,"data",name,"clr");
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			f.write(&groundArrayTexture(z,x),sizeof(short));
		}
	}
	f.close();

	// Save shadow texture file

	eopen(f,"data",name,"sdw");
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			f.write(&groundArrayShadowTexture(z,x),sizeof(short));
		}
	}
	f.close();

	// Save raytrace data file

//	raytrace();
	eopen(f,"data",name,"rtd");
	f.write(rayData,sizeof(rayData));
	f.close();

	// Save the texture list

//	textureList->save(name);
	char	listName[256];
	::splitFilename(name,0,0,listName,0);
	strcat(listName,".tex");
	textureList->save(listName);

}

#endif // LEVEL_EDITOR

/*

	CGround::meshIndex - Compute mesh index of position

*/

int	CGround::meshIndex(int y,int x) {
	int	i = y * meshStride + x;
	#ifdef LEVEL_EDITOR
	if ((x < 0) || (x > groundVisX * 2 + 1)) {
		GTFO("Bad X index");
	}
	if ((y < 0) || (y > groundVisZ * 2 + 1)) {
		GTFO("Bad Y index");
	}
	if ((i < 0) || (i >= GLOBAL_VERTEX_COUNT) || (x < 0) || (x > 81) || (y < 0) || (y > 81)) {
		GTFO("Bad index");
	}
	#endif
	return(i);
}

///*
//
//	shade - Figure out if tile vertex is in shadow
//
//*/
//
//const float	fullShadowScalar = 1.0 - float(GROUND_SHADOW_OPACITY) / float(0xffff);
//
//static void	shade(int i,unsigned char s) {
//	if (useGroundLights == 0 || lightning > 0) {
//		vertexStruct *v = &vertexList[i];
//		if (fullShadowFlag) {
//			v->i = int(float(s << 4) * fullShadowScalar) + lightning;
//		} else {
//			v->i = (s << 4) + lightning;
//		}
//	}
//}

const float	fullShadowScalar = 0.35 * 0.75;  // Weather system (day) ambient light and light scalar
//const float	fullShadowScalar = 0.28F * 0.75F;  // Weather system (day) ambient light and light scalar


///*
//
//	CGround::codeGroundPoint
//
//*/
//
//void	CGround::codeGroundPoint(int x,int z) {
//	CVector	v;
//
//	// Compute vertex location
//
//	int	i = meshIndex(z - zp + groundVisZ,x - xp + groundVisX);
//
//	// Code the point
//
//	x = x & maskX;
//	z = z & maskZ;
//	v.x = (float)x * fGroundXZ;
//	v.y = (float)groundArray[z * maxGroundX + x].y[0][0] * fGroundY;
//	v.z = (float)z * fGroundXZ;
//
////	worldCode[i] = g3D->returnCode(&v.x);
//////	g3D->rotatePoint(&v.x,&worldPoint[i]);
//
//#ifndef WINCE
//	worldCode[i] = g3D->returnCode(&v.x);
//#else
//	__asm(
//		"fmov.s	@r4+,fr0\n"
//		"fmov.s	@r4+,fr1\n"
//		"fmov.s	@r4+,fr2\n"
//		"fldi1	fr3\n"
//		"ftrv	xmtrx,fv0\n"
//		"mov	#0,r7\n"
//		"fcmp/gt fr2,fr0\n"
//		"bf/s	skip1\n"
//		"mov	#1,r4\n"
//		"or	r4,r7\n"
//		"skip1:\n"
//		"fcmp/gt fr2,fr1\n"
//		"bf/s	skip2\n"
//		"mov	#4,r4\n"
//		"or	r4,r7\n"
//		"skip2:\n"
//		"fneg	fr2\n"
//		"fcmp/gt fr0,fr2\n"
//		"bf/s	skip3\n"
//		"mov	#2,r4\n"
//		"or	r4,r7\n"
//		"skip3:\n"
//		"fcmp/gt fr1,fr2\n"
//		"bf/s	skip4\n"
//		"mov	#8,r4\n"
//		"or	r4,r7\n"
//		"skip4:\n"
//		"fneg	fr2\n"
//		"fcmp/gt	fr2,fr3\n"
//		"bf/s	skip5\n"
//		"mov	#0x10,r4\n"
//		"or	r4,r7\n"
//		"skip5:\n"
//		"mov.b	r7,@r5\n",
//		&v.x,&worldCode[i]
//	);
//#endif
//
//}


/*

	CGround::rotateGround - Compute view space grid coords for ground array

*/

void	CGround::rotateGround() {
	int	x,z;
	int	x1,z1,x2,z2;
	point	p;

	// Figure out visible extents to rotate

	p.x = groundVisZ * groundXZ * 256;
	p.y = groundVisZ * groundXZ * 256;
	p.z = groundVisZ * groundXZ * 256;

	point	r[5];

	r[0].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
	r[0].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
	r[0].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);

	p.x = -p.x;

	r[1].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
	r[1].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
	r[1].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);

	p.y = -p.y;

	r[2].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
	r[2].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
	r[2].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);

	p.x = -p.x;

	r[3].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
	r[3].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
	r[3].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);

	r[4].x = 0;
	r[4].y = 0;
	r[4].z = 0;

	// Compute grid coordinates of each point

	int	i;
	int	minx = 999,maxx = -999,minz = 999,maxz = -999;

	for (i = 0; i < 5; i++) {
		int	x,z;
		// Divide out ground coordinates
		x = r[i].x / (groundXZ * 256);
		z = r[i].z / (groundXZ * 256);
		// Get min/max
		if (x < minx) minx = x;
		if (z < minz) minz = z;
		if (x > maxx) maxx = x;
		if (z > maxz) maxz = z;
	}

	// Push coordinates a bit, we're dealing with cubes, not dots

	minx -= 2;
	maxx += 2;
	minz -= 2;
	maxz += 2;

	minDrawX = minx;
	minDrawZ = minz;
	maxDrawX = maxx;
	maxDrawZ = maxz;

	// Make sure we draw our bounds only

	x1 = -groundVisX;
	if (minDrawX > x1) x1 = minDrawX;

	x2 = groundVisX;
	if (maxDrawX < x2) x2 = maxDrawX;

	z1 = -groundVisZ;
	if (minDrawZ > z1) z1 = minDrawZ;

	z2 = groundVisZ;
	if (maxDrawZ < z2) z2 = maxDrawZ;

#ifdef WINCE

	// Load up matrix on DC

	SViewStack *v = g3D->getViewPtr();
	mat[0] = v->m1;
	mat[1] = v->m2;
	mat[2] = v->m3;
	mat[3] = 0.0F;
	mat[4] = v->m4;
	mat[5] = v->m5;
	mat[6] = v->m6;
	mat[7] = 0.0F;
	mat[8] = v->m7;
	mat[9] = v->m8;
	mat[10] = v->m9;
	mat[11] = 0.0F;
	mat[12] = - v->xv * mat[0] - v->yv * mat[4] - v->zv * mat[8];
	mat[13] = - v->xv * mat[1] - v->yv * mat[5] - v->zv * mat[9];
	mat[14] = - v->xv * mat[2] - v->yv * mat[6] - v->zv * mat[10];
	mat[15] = 1.0F;

	loadDCMatrix();

#endif

	// Code the points

	x1 += xp;
	z1 += zp;
	x2 += xp;
	z2 += zp;

	fogMax = g3D->getFogMax();

	for (z = z1; z <= z2; z++) {
		unsigned char *wc = &worldCode[meshIndex(z - zp + groundVisZ,x1 - xp + groundVisX)];
		CVector	v;
		v.x = (float)x1 * fGroundXZ;
		v.z = (float)z * fGroundXZ;
//		float	*g = controlPointArray[z & 0xff];
		groundStruct *g = &groundArray[(z & 0xff) * 256];
		for (x = x1; x <= x2; x++) {
//			v.y = g[x & 0xff];
			v.y = (float)((int)g[x & 0xff].y[0][0]) * fGroundY;
			#ifndef WINCE
//			*wc = g3D->returnCode(&v.x);
			*wc = g3D->returnCodeWithFog(&v.x);
			#else
			__asm(
				"fmov.s	@r4+,fr0\n"
				"fmov.s	@r4+,fr1\n"
				"fmov.s	@r4+,fr2\n"
				"fldi1	fr3\n"
				"ftrv	xmtrx,fv0\n"
				"mov	#0,r7\n"
				"fcmp/gt fr2,fr0\n"
				"bf/s	skip1\n"
				"mov	#1,r4\n"
				"or	r4,r7\n"
				"skip1:\n"
				"fcmp/gt fr2,fr1\n"
				"bf/s	skip2\n"
				"mov	#4,r4\n"
				"or	r4,r7\n"
				"skip2:\n"
				"fneg	fr2\n"
				"fcmp/gt fr0,fr2\n"
				"bf/s	skip3\n"
				"mov	#2,r4\n"
				"or	r4,r7\n"
				"skip3:\n"
				"fcmp/gt fr1,fr2\n"
				"bf/s	skip4\n"
				"mov	#8,r4\n"
				"or	r4,r7\n"
				"skip4:\n"
				"fneg	fr2\n"
				"fcmp/gt	fr2,fr3\n"
				"bf/s	skip5\n"
				"mov	#0x10,r4\n"
				"or	r4,r7\n"
				"skip5:\n"
				"fmov.s		@r6,fr3\n"
				"fcmp/gt	fr3,fr2\n"
				"bf/s	skip6\n"
				"mov	#0x20,r4\n"
				"or	r4,r7\n"
				"skip6:\n"
				"mov.b	r7,@r5\n",
				&v.x,wc,&fogMax
			);
			#endif
			wc++;
			v.x += fGroundXZ;
		}
	}

	// Setup clip equation

	CVector	p1,s1,s2,s3;
	p1.x = 0.0F;
	p1.y = 0.0F;
	p1.z = fogMax;
	g3D->screenToWorld(&p1.x,&s1.x);
	p1.x = 10.0F;
	p1.y = 0.0F;
	p1.z = fogMax;
	g3D->screenToWorld(&p1.x,&s2.x);
	p1.x = 10.0F;
	p1.y = 10.0F;
	p1.z = fogMax;
	g3D->screenToWorld(&p1.x,&s3.x);

	// Three points give us a plane equation

	CVector	delta1,delta2;
	delta1 = s2 - s1;
	delta2 = s3 - s2;
	CVector	normal;
	normal = delta1.crossProduct(delta2);
	normal.normalize();
	userA = -normal.x;
	userB = -normal.y;
	userC = -normal.z;
	userD = normal.dotProduct(s1);

}

///*
//
//	CGround::selectTexture - Select current texture
//
//*/
//
//void	CGround::selectTexture(int x,int z) {
//	int	i;
//
//	// Get texture index
//
//	i = groundArray[z * maxGroundX + x].shadowTexture;
//	if (i == NO_GROUND_SHADOW || i == FULL_GROUND_SHADOW) {
//		i = groundArray[z * maxGroundX + x].texture;
//	}
//	if (lastTexture != i) {
//		flushRenderList();
//		textureList->select(i);
//		lastTexture = i;
//	}
//
//}

int	CGround::selectTexture(int x,int z) {
	int	i;

	// Get texture index
	
	x = x & 0xff;
	z = z & 0xff;

	i = groundArray[z * maxGroundX + x].shadowTexture;
	if (i == NO_GROUND_SHADOW || i == FULL_GROUND_SHADOW) {
		i = groundArray[z * maxGroundX + x].texture;
	}
	return i;

}


///*
//
//	CGround::drawTile - Draw a ground tile
//
//*/
//
//void	CGround::drawTile(int x,int z) {
//
//	// Check which tile to draw
//
//	int	d = groundArray[(z & maskZ) * maxGroundX + (x & maskX)].detail;
//
//	switch(d) {
//		case 0 :
//			drawTile0HW(x,z);
//			break;
//		case 1 :
//			drawTile1HW(x,z);
//			break;
//		case 2 :
//			drawTile2HW(x,z);
//			break;
//		default :
//			GTFO("CGround::drawTile - Bad detail level");
//			break;
//	}
//
////	#ifdef LEVEL_EDITOR
////		if (tileOutlineLevel) outlineTile(gv0,gv1,gv2,gv3);
////	#endif
//
//}

static int	vi0, vi1, vi2, vi3;

static void	beginFullShadowTile(int x, int z, 
		                    int gv0, int gv1, int gv2, int gv3, 
		                    groundStruct *g0, groundStruct *g1, groundStruct *g2, groundStruct *g3) {
//	// Is this tile under full shadow?
//	if (gGround->getShadowTexture(z,x) == FULL_GROUND_SHADOW) {
//		// Save shared vertex intensities
//		vi0 = vertexList[gv0].i;
//		vi1 = vertexList[gv1].i;
//		vi2 = vertexList[gv2].i;
//		vi3 = vertexList[gv3].i;
//		// Set flag
//		fullShadowFlag = 1;
//		// Shade shared vertices
//		shade(gv0,g0->shade[0][0]);
//		shade(gv1,g1->shade[0][0]);
//		shade(gv2,g2->shade[0][0]);
//		shade(gv3,g3->shade[0][0]);
//	}
}

static void	endFullShadowTile(int gv0, int gv1, int gv2, int gv3) {
//	// Is this tile under full shadow?
//	if (fullShadowFlag) {
//		// Set flag
//		fullShadowFlag = 0;
//		// Restore shared vertex intensities
//		vertexList[gv0].i = vi0;
//		vertexList[gv1].i = vi1;
//		vertexList[gv2].i = vi2;
//		vertexList[gv3].i = vi3;
//	}
}


/*

	CGround::drawTile2HW - Draw a ground tile

*/

static unsigned short	pl2[32 * 3] = {

	// Strip 1, 16 triangles, 2 rows

	 0, 5, 6,
	 0, 6, 1,
	 1, 6, 2,
	 2, 6, 7,
	 7, 8, 2,
	 2, 8, 3,
	 3, 8, 4,
	 4, 8, 9,

	 9, 8,14,
	14, 8,13,
	13, 8,12,
	12, 8, 7,
	 7, 6,12,
	12, 6,11,
	11, 6,10,
	10, 6, 5,

	// Strip 2, 16 triangles, 2 rows

	10,15,16,
	10,16,11,
	11,16,12,
	12,16,17,
	17,18,12,
	12,18,13,
	13,18,14,
	14,18,19,

	19,18,24,
	24,18,23,
	23,18,22,
	22,18,17,
	17,16,22,
	22,16,21,
	21,16,20,
	20,16,15

};

#define	P0 ((int)g0->y[0][0])
#define P1 ((int)g0->y[0][1])
#define P2 ((int)g0->y[0][2])
#define P3 ((int)g0->y[0][3])
#define P4 ((int)g1->y[0][0])

#define	P5 ((int)g0->y[1][0])
#define P6 ((int)g0->y[1][1])
#define P7 ((int)g0->y[1][2])
#define P8 ((int)g0->y[1][3])
#define P9 ((int)g1->y[1][0])

#define	P10 ((int)g0->y[2][0])
#define P11 ((int)g0->y[2][1])
#define P12 ((int)g0->y[2][2])
#define P13 ((int)g0->y[2][3])
#define P14 ((int)g1->y[2][0])

#define	P15 ((int)g0->y[3][0])
#define P16 ((int)g0->y[3][1])
#define P17 ((int)g0->y[3][2])
#define P18 ((int)g0->y[3][3])
#define P19 ((int)g1->y[3][0])

#define	P20 ((int)g3->y[0][0])
#define P21 ((int)g3->y[0][1])
#define P22 ((int)g3->y[0][2])
#define P23 ((int)g3->y[0][3])
#define P24 ((int)g2->y[0][0])

#define	P25 ((int)g5->y[3][0])
#define	P26 ((int)g5->y[3][1])
#define	P27 ((int)g5->y[3][2])
#define	P28 ((int)g5->y[3][3])
#define	P29 ((int)g6->y[3][0])

#define P30 ((int)g1->y[0][1])
#define P31 ((int)g1->y[1][1])
#define P32 ((int)g1->y[2][1])
#define P33 ((int)g1->y[3][1])
#define P34 ((int)g2->y[0][1])

#define P35 ((int)g3->y[1][0])
#define P36 ((int)g3->y[1][1])
#define P37 ((int)g3->y[1][2])
#define P38 ((int)g3->y[1][3])
#define P39 ((int)g2->y[1][0])

#define P40 ((int)g4->y[0][3])
#define P41 ((int)g4->y[1][3])
#define P42 ((int)g4->y[2][3])
#define P43 ((int)g4->y[3][3])
#define P44 ((int)g8->y[0][3])

const float	nsy = 1.0;
//const float	nsxz = 8.0 / 256.0 / 64.0;
const float	nsxz = 8.0 / 256.0 / 16.0;

#define	N(p1,p2) (float)(p2 - p1) * nsxz

#ifdef WINCE
#define textureX(x) ((x) / 8192.0F)
#define textureY(x) ((x) / 8192.0F)
#else
#define textureX(x) ((x) / 256.0F)
#define textureY(x) ((x) / 256.0F)
#endif

//#define	C0 g0->shade[0][0]
//#define C1 g0->shade[0][1]
//#define C2 g0->shade[0][2]
//#define C3 g0->shade[0][3]
//#define C4 g1->shade[0][0]
//
//#define	C5 g0->shade[1][0]
//#define C6 g0->shade[1][1]
//#define C7 g0->shade[1][2]
//#define C8 g0->shade[1][3]
//#define C9 g1->shade[1][0]
//
//#define	C10 g0->shade[2][0]
//#define C11 g0->shade[2][1]
//#define C12 g0->shade[2][2]
//#define C13 g0->shade[2][3]
//#define C14 g1->shade[2][0]
//
//#define	C15 g0->shade[3][0]
//#define C16 g0->shade[3][1]
//#define C17 g0->shade[3][2]
//#define C18 g0->shade[3][3]
//#define C19 g1->shade[3][0]
//
//#define	C20 g3->shade[0][0]
//#define C21 g3->shade[0][1]
//#define C22 g3->shade[0][2]
//#define C23 g3->shade[0][3]
//#define C24 g2->shade[0][0]

//static unsigned int	shadeMe(unsigned char c) {
//	return(0xffffffff);
//}

static void	normalize(SVertex *vl,int vc,int inFullShadow) {
	float	l;

	// Normalize surface normals - we can do this pretty quickly, and
	// we don't have to do this all the time, since we are cached

	while (vc > 0) {

		// Get actual surface normal from location

		#ifdef WINCE
		if ((gWeather->getTime() == TOD_NIGHT) || (gWeather->getTime() == TOD_PITCH_BLACK)) {
		#endif

			//!KLUDGE! Do this at night or pitch black only - that is
			//	   when we light up the ground.  WinCE doesn't cull
			//	   correctly with these normals.   Jesus.   Always do
			//	   this correctly on PC

			gGround->fGroundNormal2(&vl->x,&vl->nx);

		#ifdef WINCE
		}
		#endif

		//!TEST! Apply ray data
		#ifndef WINCE
		if (gWeather->getTime() == TOD_MIDDAY) {
			int	x = (int)vl->x / 8;
			int	z = (int)vl->z / 8;
			int	pos = (z & 1023) * 1024 + (x & 1023);
			int	bit = pos & 7;
			if (rayData[pos / 8] & bitTable[bit]) {
				l = fullShadowScalar / sqrt(vl->nx * vl->nx + vl->ny * vl->ny + vl->nz * vl->nz);
				vl->nx *= l;
				vl->ny *= l;
				vl->nz *= l;
			} else {
				l = 1.0F / sqrt(vl->nx * vl->nx + vl->ny * vl->ny + vl->nz * vl->nz);
				vl->nx *= l;
				vl->ny *= l;
				vl->nz *= l;
			}
		} else {
		#endif
			l = 1.0F / sqrt(vl->nx * vl->nx + vl->ny * vl->ny + vl->nz * vl->nz);
			vl->nx *= l;
			vl->ny *= l;
			vl->nz *= l;
		#ifndef WINCE
		}
		#endif
		if (inFullShadow) {
			vl->nx *= fullShadowScalar;
			vl->ny *= fullShadowScalar;
			vl->nz *= fullShadowScalar;
		}
		if (vl->y < fWaterHeight) {
			const float maxDepth = 50.0F;
			float	t = fWaterHeight - vl->y;
			if (t > maxDepth) t = maxDepth;
			t = 1.0F - t / maxDepth;
			vl->nx *= t;
			vl->ny *= t;
			vl->nz *= t;
		}

		vl++;
		vc--;
	}
}





void	CGround::drawTile2HW(int x,int z) {
	int	baseX,baseZ;
	groundStruct	*g0,*g1,*g2,*g3,*g4,*g5,*g6,*g8;

	// Compute base coordinates

	baseZ = (z - zp + groundVisZ) & 0xff;
	baseX = (x - xp + groundVisX) & 0xff;

	// Get ground coordinates

	gv0 = meshIndex(baseZ,baseX);
//	gv1 = meshIndex(baseZ,baseX + 1);
//	gv2 = meshIndex(baseZ + 1,baseX + 1);
//	gv3 = meshIndex(baseZ + 1,baseX);
	gv1 = gv0 + 1;
	gv2 = gv0 + meshStride + 1;
	gv3 = gv0 + meshStride;

	// Turn on HW clipper if necessary

	int	needToClip = 0;
#ifdef WINCE
	if (((worldCode[gv0] | worldCode[gv1] | worldCode[gv2] | worldCode[gv3]) & 0x10) != 0) {
		needToClip = 1;
	}
#endif

	// Check if we're cached

	int	tag = (z & tagMask) * cacheSize + (x & tagMask);
	if (vertexCacheTag[tag] == z * 256 + x) {
		if (needToClip) {
			clipped[tag] = 1;
			addToClipList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
		} else {
			clipped[tag] = 0;
			addToRenderList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
		}
		return;
	}

	// Build directly into our cache

	SVertex *vList = vertexCache[tag];

	// Get four corner points

	g0 = &groundArray[z * maxGroundX + x];
	g1 = &groundArray[z * maxGroundX + ((x + 1) & maskX)];
	g2 = &groundArray[((z + 1) & maskZ) * maxGroundX + ((x + 1) & maskX)];
	g3 = &groundArray[((z + 1) & maskZ) * maxGroundX + x];

	// And two other sides

	g4 = &groundArray[z * maxGroundX + ((x - 1) & maskX)];
	g5 = &groundArray[((z - 1) & maskZ) * maxGroundX + x];

	// And extra corners

	g6 = &groundArray[((z - 1) & maskZ) * maxGroundX + ((x + 1) & maskX)];
	g8 = &groundArray[((z + 1) & maskZ) * maxGroundX + ((x - 1) & maskX)];

	// Make floating point versions of coordinates

	float	fx = (float)x * fGroundXZ;
	float	fz = (float)z * fGroundXZ;

	if ((x < groundVisX) && (xp > 256 - groundVisX)) fx += 256.0F * 32.0F;
	if ((x > 256 - groundVisX) && (xp < groundVisX)) fx -= 256.0F * 32.0F;
	if ((z < groundVisZ) && (zp > 256 - groundVisZ)) fz += 256.0F * 32.0F;
	if ((z > 256 - groundVisX) && (zp < groundVisX)) fz -= 256.0F * 32.0F;

	// Compute texture u1,v1

	float	u1,v1;
#ifdef WINCE
	int	tex = selectTexture(x,z);
	u1 = (float)(tex & 0x1f) / 32.0F;
	v1 = (float)(tex / 32) / 32.0F;
#else
	u1 = 0.0F;
	v1 = 0.0F;
#endif	

	// Row 0

	vList[0].x = fx;
	vList[0].y = (float)P0 * fGroundY;
	vList[0].z = fz;
	vList[0].nx = N(P1,P40);
	vList[0].ny = nsy;
	vList[0].nz = N(P5,P25);
//	vList[0].reserved = 0;
//	vList[0].bgra = shadeMe(C0);
//	vList[0].spec = 0;
	vList[0].u = u1 + textureX(8.0F);
	vList[0].v = v1 + textureY(248.0F);

	vList[1].x = fx + fGroundXZ * 0.25F;
	if (g0->detail != g5->detail) {
		vList[1].y = (float)(P0 + P2) * fGroundY * 0.5F;
	} else {
		vList[1].y = (float)P1 * fGroundY;
	}
	vList[1].z = fz;
	vList[1].nx = N(P2,P0);
	vList[1].ny = nsy;
	vList[1].nz = N(P6,P26);
//	vList[1].reserved = 0;
//	vList[1].bgra = shadeMe(C1);
//	vList[1].spec = 0;
	vList[1].u = u1 + textureX(68.0F);
	vList[1].v = v1 + textureY(248.0F);

	vList[2].x = fx + fGroundXZ * 0.5F;
	vList[2].y = (float)P2 * fGroundY;
	vList[2].z = fz;
	vList[2].nx = N(P3,P1);
	vList[2].ny = nsy;
	vList[2].nz = N(P7,P27);
//	vList[2].reserved = 0;
//	vList[2].bgra = shadeMe(C2);
//	vList[2].spec = 0;
	vList[2].u = u1 + textureX(128.0F);
	vList[2].v = v1 + textureY(248.0F);

	vList[3].x = fx + fGroundXZ * 0.75F;
	if (g0->detail != g5->detail) {
		vList[3].y = (float)(P2 + P4) * fGroundY * 0.5F;
	} else {
		vList[3].y = (float)P3 * fGroundY;
	}
	vList[3].z = fz;
	vList[3].nx = N(P4,P2);
	vList[3].ny = nsy;
	vList[3].nz = N(P8,P28);
//	vList[3].reserved = 0;
//	vList[3].bgra = shadeMe(C3);
//	vList[3].spec = 0;
	vList[3].u = u1 + textureX(188.0F);
	vList[3].v = v1 + textureY(248.0F);

	vList[4].x = fx + fGroundXZ;
	vList[4].y = (float)P4 * fGroundY;
	vList[4].z = fz;
	vList[4].nx = N(P30,P3);
	vList[4].ny = nsy;
	vList[4].nz = N(P9,P29);
//	vList[4].reserved = 0;
//	vList[4].bgra = shadeMe(C4);
//	vList[4].spec = 0;
	vList[4].u = u1 + textureX(248.0F);
	vList[4].v = v1 + textureY(248.0F);

	// Row 1

	vList[5].x = fx;
	if (g4->detail != g0->detail) {
		vList[5].y = (float)(P0 + P10) * fGroundY * 0.5F;
	} else {
		vList[5].y = (float)P5 * fGroundY;
	}
	vList[5].z = fz + fGroundXZ * 0.25F;
	vList[5].nx = N(P6,P41);
	vList[5].ny = nsy;
	vList[5].nz = N(P10,P0);
//	vList[5].reserved = 0;
//	vList[5].bgra = shadeMe(C5);
//	vList[5].spec = 0;
	vList[5].u = u1 + textureX(8.0);
	vList[5].v = v1 + textureY(188.0);

	vList[6].x = fx + fGroundXZ * 0.25F;
	vList[6].y = (float)P6 * fGroundY;
	vList[6].z = fz + fGroundXZ * 0.25F;
	vList[6].nx = N(P7,P5);
	vList[6].ny = nsy;
	vList[6].nz = N(P11,P1);
//	vList[6].reserved = 0;
//	vList[6].bgra = shadeMe(C6);
//	vList[6].spec = 0;
	vList[6].u = u1 + textureX(68.0F);
	vList[6].v = v1 + textureY(188.0F);

	vList[7].x = fx + fGroundXZ * 0.5F;
	vList[7].y = (float)P7 * fGroundY;
	vList[7].z = fz + fGroundXZ * 0.25F;
	vList[7].nx = N(P8,P6);
	vList[7].ny = nsy;
	vList[7].nz = N(P12,P2);
//	vList[7].reserved = 0;
//	vList[7].bgra = shadeMe(C7);
//	vList[7].spec = 0;
	vList[7].u = u1 + textureX(128.0F);
	vList[7].v = v1 + textureY(188.0F);

	vList[8].x = fx + fGroundXZ * 0.75F;
	vList[8].y = (float)P8 * fGroundY;
	vList[8].z = fz + fGroundXZ * 0.25F;
	vList[8].nx = N(P9,P7);
	vList[8].ny = nsy;
	vList[8].nz = N(P13,P3);
//	vList[8].reserved = 0;
//	vList[8].bgra = shadeMe(C8);
//	vList[8].spec = 0;
	vList[8].u = u1 + textureX(188.0F);
	vList[8].v = v1 + textureY(188.0F);

	vList[9].x = fx + fGroundXZ;
	if (g1->detail != g0->detail) {
		vList[9].y = (float)(P4 + P14) * fGroundY * 0.5F;
	} else {
		vList[9].y = (float)P9 * fGroundY;
	}
	vList[9].z = fz + fGroundXZ * 0.25F;
	vList[9].nx = N(P31,P8);
	vList[9].ny = nsy;
	vList[9].nz = N(P14,P4);
//	vList[9].reserved = 0;
//	vList[9].bgra = shadeMe(C9);
//	vList[9].spec = 0;
	vList[9].u = u1 + textureX(248.0F);
	vList[9].v = v1 + textureY(188.0F);

	// Row 2

	vList[10].x = fx;
	vList[10].y = (float)P10 * fGroundY;
	vList[10].z = fz + fGroundXZ * 0.5F;
	vList[10].nx = N(P11,P42);
	vList[10].ny = nsy;
	vList[10].nz = N(P15,P5);
//	vList[10].reserved = 0;
//	vList[10].bgra = shadeMe(C10);
//	vList[10].spec = 0;
	vList[10].u = u1 + textureX(8.0F);
	vList[10].v = v1 + textureY(128.0F);

	vList[11].x = fx + fGroundXZ * 0.25F;
	vList[11].y = (float)P11 * fGroundY;
	vList[11].z = fz + fGroundXZ * 0.5F;
	vList[11].nx = N(P12,P10);
	vList[11].ny = nsy;
	vList[11].nz = N(P10,P6);
//	vList[11].reserved = 0;
//	vList[11].bgra = shadeMe(C11);
//	vList[11].spec = 0;
	vList[11].u = u1 + textureX(68.0F);
	vList[11].v = v1 + textureY(128.0F);

	vList[12].x = fx + fGroundXZ * 0.5F;
	vList[12].y = (float)P12 * fGroundY;
	vList[12].z = fz + fGroundXZ * 0.5F;
	vList[12].nx = N(P13,P11);
	vList[12].ny = nsy;
	vList[12].nz = N(P17,P7);
//	vList[12].reserved = 0;
//	vList[12].bgra = shadeMe(C12);
//	vList[12].spec = 0;
	vList[12].u = u1 + textureX(128.0F);
	vList[12].v = v1 + textureY(128.0F);

	vList[13].x = fx + fGroundXZ * 0.75F;
	vList[13].y = (float)P13 * fGroundY;
	vList[13].z = fz + fGroundXZ * 0.5F;
	vList[13].nx = N(P14,P12);
	vList[13].ny = nsy;
	vList[13].nz = N(P18,P8);
//	vList[13].reserved = 0;
//	vList[13].bgra = shadeMe(C13);
//	vList[13].spec = 0;
	vList[13].u = u1 + textureX(188.0F);
	vList[13].v = v1 + textureY(128.0F);

	vList[14].x = fx + fGroundXZ;
	vList[14].y = (float)P14 * fGroundY;
	vList[14].z = fz + fGroundXZ * 0.5F;
	vList[14].nx = N(P31,P8);
	vList[14].ny = nsy;
	vList[14].nz = N(P19,P9);
//	vList[14].reserved = 0;
//	vList[14].bgra = shadeMe(C14);
//	vList[14].spec = 0;
	vList[14].u = u1 + textureX(248.0F);
	vList[14].v = v1 + textureY(128.0F);

	// Row 3

	vList[15].x = fx;
	if (g4->detail != g0->detail) {
		vList[15].y = (float)(P10 + P20) * fGroundY * 0.5F;
	} else {
		vList[15].y = (float)P15 * fGroundY;
	}
	vList[15].z = fz + fGroundXZ * 0.75F;
	vList[15].nx = N(P16,P43);
	vList[15].ny = nsy;
	vList[15].nz = N(P20,P10);
//	vList[15].reserved = 0;
//	vList[15].bgra = shadeMe(C15);
//	vList[15].spec = 0;
	vList[15].u = u1 + textureX(8.0F);
	vList[15].v = v1 + textureY(68.0F);

	vList[16].x = fx + fGroundXZ * 0.25F;
	vList[16].y = (float)P16 * fGroundY;
	vList[16].z = fz + fGroundXZ * 0.75F;
	vList[16].nx = N(P17,P15);
	vList[16].ny = nsy;
	vList[16].nz = N(P21,P11);
//	vList[16].reserved = 0;
//	vList[16].bgra = shadeMe(C16);
//	vList[16].spec = 0;
	vList[16].u = u1 + textureX(68.0F);
	vList[16].v = v1 + textureY(68.0F);

	vList[17].x = fx + fGroundXZ * 0.5F;
	vList[17].y = (float)P17 * fGroundY;
	vList[17].z = fz + fGroundXZ * 0.75F;
	vList[17].nx = N(P18,P16);
	vList[17].ny = nsy;
	vList[17].nz = N(P22,P12);
//	vList[17].reserved = 0;
//	vList[17].bgra = shadeMe(C17);
//	vList[17].spec = 0;
	vList[17].u = u1 + textureX(128.0F);
	vList[17].v = v1 + textureY(68.0F);

	vList[18].x = fx + fGroundXZ * 0.75F;
	vList[18].y = (float)P18 * fGroundY;
	vList[18].z = fz + fGroundXZ * 0.75F;
	vList[18].nx = N(P19,P17);
	vList[18].ny = nsy;
	vList[18].nz = N(P23,P13);
//	vList[18].reserved = 0;
//	vList[18].bgra = shadeMe(C18);
//	vList[18].spec = 0;
	vList[18].u = u1 + textureX(188.0F);
	vList[18].v = v1 + textureY(68.0F);

	vList[19].x = fx + fGroundXZ;
	if (g1->detail != g0->detail) {
		vList[19].y = (float)(P14 + P24) * fGroundY * 0.5F;
	} else {
		vList[19].y = (float)P19 * fGroundY;
	}
	vList[19].z = fz + fGroundXZ * 0.75F;
	vList[19].nx = N(P33,P18);
	vList[19].ny = nsy;
	vList[19].nz = N(P24,P14);
//	vList[19].reserved = 0;
//	vList[19].bgra = shadeMe(C19);
//	vList[19].spec = 0;
	vList[19].u = u1 + textureX(248.0F);
	vList[19].v = v1 + textureY(68.0F);

	// Row 4

	vList[20].x = fx;
	vList[20].y = (float)P20 * fGroundY;
	vList[20].z = fz + fGroundXZ;
	vList[20].nx = N(P21,P44);
	vList[20].ny = nsy;
	vList[20].nz = N(P35,P15);
//	vList[20].reserved = 0;
//	vList[20].bgra = shadeMe(C20);
//	vList[20].spec = 0;
	vList[20].u = u1 + textureX(8.0F);
	vList[20].v = v1 + textureY(8.0F);

	vList[21].x = fx + fGroundXZ * 0.25F;
	if (g0->detail != g3->detail) {
		vList[21].y = (float)(P20 + P22) * fGroundY * 0.5F;
	} else {
		vList[21].y = (float)P21 * fGroundY;
	}
	vList[21].z = fz + fGroundXZ;
	vList[21].nx = N(P22,P20);
	vList[21].ny = nsy;
	vList[21].nz = N(P36,P16);
//	vList[21].reserved = 0;
//	vList[21].bgra = shadeMe(C21);
//	vList[21].spec = 0;
	vList[21].u = u1 + textureX(68.0F);
	vList[21].v = v1 + textureY(8.0F);

	vList[22].x = fx + fGroundXZ * 0.5F;
	vList[22].y = (float)P22 * fGroundY;
	vList[22].z = fz + fGroundXZ;
	vList[22].nx = N(P23,P21);
	vList[22].ny = nsy;
	vList[22].nz = N(P37,P17);
//	vList[22].reserved = 0;
//	vList[22].bgra = shadeMe(C22);
//	vList[22].spec = 0;
	vList[22].u = u1 + textureX(128.0F);
	vList[22].v = v1 + textureY(8.0F);

	vList[23].x = fx + fGroundXZ * 0.75F;
	if (g0->detail != g3->detail) {
		vList[23].y = (float)(P22 + P24) * fGroundY * 0.5F;
	} else {
		vList[23].y = (float)P23 * fGroundY;
	}
	vList[23].z = fz + fGroundXZ;
	vList[23].nx = N(P24,P22);
	vList[23].ny = nsy;
	vList[23].nz = N(P38,P18);
//	vList[23].reserved = 0;
//	vList[23].bgra = shadeMe(C23);
//	vList[23].spec = 0;
	vList[23].u = u1 + textureX(188.0F);
	vList[23].v = v1 + textureY(8.0F);

	vList[24].x = fx + fGroundXZ;
	vList[24].y = (float)P24 * fGroundY;
	vList[24].z = fz + fGroundXZ;
	vList[24].nx = N(P34,P23);
	vList[24].ny = nsy;
	vList[24].nz = N(P39,P19);
//	vList[24].reserved = 0;
//	vList[24].bgra = shadeMe(C24);
//	vList[24].spec = 0;
	vList[24].u = u1 + textureX(248.0F);
	vList[24].v = v1 + textureY(8.0F);

	// Normalize normals

//	normalize(vList,25,groundArrayShadowTexture(z,x) == FULL_GROUND_SHADOW);
	normalize(vList,25,g0->shadowTexture == FULL_GROUND_SHADOW);

//	// Draw polygons
//
//	g3D->polyList(vList,25,pl2,32);

	#ifdef LEVEL_EDITOR
		if      (tileOutlineLevel == 1) outlineTile(z,x);
		else if (tileOutlineLevel == 2) outlineTile(vList,25,pl2,32);
	#endif

	// Cache it

//	memcpy(vertexCache[tag],vList,25 * sizeof(SVertex));
	vertexCount[tag] = 25;
	memcpy(faceCache[tag],pl2,32 * 3 * sizeof(unsigned short));
	faceCount[tag] = 32;
	vertexCacheTag[tag] = z * 256 + x;

	// Add it to render list

	if (needToClip) {
		clipped[tag] = 1;
		addToClipList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
	} else {
		clipped[tag] = 0;
		addToRenderList(vList,25,faceCache[tag],32);
	}

}

/*

	CGround::drawTile1HW - Draw a ground tile

*/

static unsigned short	pl1[32][3];

void	CGround::drawTile1HW(int x,int z) {
//	int	baseX,baseZ;
	groundStruct	*g0,*g1,*g2,*g3,*g4,*g5,*g6,*g8;

//	// Compute base coordinates
//
//	baseZ = (z - zp + groundVisZ) & maskZ;
//	baseX = (x - xp + groundVisX) & maskX;
//
//	// Get ground coordinates
//
//	gv0 = meshIndex(baseZ,baseX);
//	gv1 = meshIndex(baseZ,baseX + 1);
//	gv2 = meshIndex(baseZ + 1,baseX + 1);
//	gv3 = meshIndex(baseZ + 1,baseX);
//
//	// Perform quick vis check
//
//	if ((worldCode[gv0] & worldCode[gv1] & worldCode[gv2] & worldCode[gv3]) != 0) {
//		return;
//	}
//
//	// Turn on HW clipper if necessary
//
//	if (((worldCode[gv0] | worldCode[gv1] | worldCode[gv2] | worldCode[gv3]) & 0x10) != 0) {
//		g3D->enableClipping();
//	} else {
//		g3D->disableClipping();
//	}

	// Check if we're cached

	int	tag = (z & tagMask) * cacheSize + (x & tagMask);
	if (vertexCacheTag[tag] == z * 256 + x) {
//		g3D->polyList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
//		addToRenderList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
		backClipCheck(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
		return;
	}

	// Build into our cache

	SVertex *vList = vertexCache[tag];

	// Get four corner points

	g0 = &groundArray[z * maxGroundX + x];
	g1 = &groundArray[z * maxGroundX + ((x + 1) & maskX)];
	g2 = &groundArray[((z + 1) & maskZ) * maxGroundX + ((x + 1) & maskX)];
	g3 = &groundArray[((z + 1) & maskZ) * maxGroundX + x];

	// And two other sides

	g4 = &groundArray[z * maxGroundX + ((x - 1) & maskX)];
	g5 = &groundArray[((z - 1) & maskZ) * maxGroundX + x];

	// And extra corners

	g6 = &groundArray[((z - 1) & maskZ) * maxGroundX + ((x + 1) & maskX)];
	g8 = &groundArray[((z + 1) & maskZ) * maxGroundX + ((x - 1) & maskX)];

	// Make floating point versions of coordinates

	float	fx = (float)x * fGroundXZ;
	float	fz = (float)z * fGroundXZ;

	if ((x < groundVisX) && (xp > 256 - groundVisX)) fx += 256.0F * 32.0F;
	if ((x > 256 - groundVisX) && (xp < groundVisX)) fx -= 256.0F * 32.0F;
	if ((z < groundVisZ) && (zp > 256 - groundVisZ)) fz += 256.0F * 32.0F;
	if ((z > 256 - groundVisX) && (zp < groundVisX)) fz -= 256.0F * 32.0F;

	// Compute texture u1,v1

	float	u1,v1;
#ifdef WINCE
	int	tex = selectTexture(x,z);
	u1 = (float)(tex & 0x1f) / 32.0F;
	v1 = (float)(tex / 32) / 32.0F;
#else
	u1 = 0.0F;
	v1 = 0.0F;
#endif	

	// Gen the basic verticies

	vList[0].x = fx;
	vList[0].y = (float)P0 * fGroundY;
	vList[0].z = fz;
	vList[0].nx = N(P1,P40);
	vList[0].ny = nsy;
	vList[0].nz = N(P5,P25);
//	vList[0].reserved = 0;
//	vList[0].bgra = shadeMe(C0);
//	vList[0].spec = 0;
	vList[0].u = u1 + textureX(8.0F);
	vList[0].v = v1 + textureY(248.0F);

	vList[1].x = fx + fGroundXZ * 0.5F;
	vList[1].y = (float)P2 * fGroundY;
	vList[1].z = fz;
	vList[1].nx = N(P3,P1);
	vList[1].ny = nsy;
	vList[1].nz = N(P7,P27);
//	vList[1].reserved = 0;
//	vList[1].bgra = shadeMe(C2);
//	vList[1].spec = 0;
	vList[1].u = u1 + textureX(128.0F);
	vList[1].v = v1 + textureY(248.0F);

	vList[2].x = fx + fGroundXZ;
	vList[2].y = (float)P4 * fGroundY;
	vList[2].z = fz;
	vList[2].nx = N(P30,P3);
	vList[2].ny = nsy;
	vList[2].nz = N(P9,P29);
//	vList[2].reserved = 0;
//	vList[2].bgra = shadeMe(C4);
//	vList[2].spec = 0;
	vList[2].u = u1 + textureX(248.0F);
	vList[2].v = v1 + textureY(248.0F);

	vList[3].x = fx;
	vList[3].y = (float)P10 * fGroundY;
	vList[3].z = fz + fGroundXZ * 0.5F;
	vList[3].nx = N(P11,P42);
	vList[3].ny = nsy;
	vList[3].nz = N(P15,P5);
//	vList[3].reserved = 0;
//	vList[3].bgra = shadeMe(C10);
//	vList[3].spec = 0;
	vList[3].u = u1 + textureX(8.0F);
	vList[3].v = v1 + textureY(128.0F);

	vList[4].x = fx + fGroundXZ * 0.5F;
	vList[4].y = (float)P12 * fGroundY;
	vList[4].z = fz + fGroundXZ * 0.5F;
	vList[4].nx = N(P13,P11);
	vList[4].ny = nsy;
	vList[4].nz = N(P17,P7);
//	vList[4].reserved = 0;
//	vList[4].bgra = shadeMe(C12);
//	vList[4].spec = 0;
	vList[4].u = u1 + textureX(128.0F);
	vList[4].v = v1 + textureY(128.0F);

	vList[5].x = fx + fGroundXZ;
	vList[5].y = (float)P14 * fGroundY;
	vList[5].z = fz + fGroundXZ * 0.5F;
	vList[5].nx = N(P31,P8);
	vList[5].ny = nsy;
	vList[5].nz = N(P19,P9);
//	vList[5].reserved = 0;
//	vList[5].bgra = shadeMe(C14);
//	vList[5].spec = 0;
	vList[5].u = u1 + textureX(248.0F);
	vList[5].v = v1 + textureY(128.0F);

	vList[6].x = fx;
	vList[6].y = (float)P20 * fGroundY;
	vList[6].z = fz + fGroundXZ;
	vList[6].nx = N(P21,P44);
	vList[6].ny = nsy;
	vList[6].nz = N(P35,P15);
//	vList[6].reserved = 0;
//	vList[6].bgra = shadeMe(C20);
//	vList[6].spec = 0;
	vList[6].u = u1 + textureX(8.0F);
	vList[6].v = v1 + textureY(8.0F);

	vList[7].x = fx + fGroundXZ * 0.5F;
	vList[7].y = (float)P22 * fGroundY;
	vList[7].z = fz + fGroundXZ;
	vList[7].nx = N(P23,P21);
	vList[7].ny = nsy;
	vList[7].nz = N(P37,P17);
//	vList[7].reserved = 0;
//	vList[7].bgra = shadeMe(C22);
//	vList[7].spec = 0;
	vList[7].u = u1 + textureX(128.0F);
	vList[7].v = v1 + textureY(8.0F);

	vList[8].x = fx + fGroundXZ;
	vList[8].y = (float)P24 * fGroundY;
	vList[8].z = fz + fGroundXZ;
	vList[8].nx = N(P34,P23);
	vList[8].ny = nsy;
	vList[8].nz = N(P39,P19);
//	vList[8].reserved = 0;
//	vList[8].bgra = shadeMe(C24);
//	vList[8].spec = 0;
	vList[8].u = u1 + textureX(248.0F);
	vList[8].v = v1 + textureY(8.0F);

	// Reset poly counter

	int	pc = 0;
	int	vc = 9;

	// Gen bottom wall triangles

	if (g5->detail > g0->detail) {

		// Generate extra center vertex

		SVertex *v = &vList[vc + 0];
		v->x = fx + fGroundXZ * 0.25F;
		v->y = (float)(P0 + P2) * fGroundY * 0.5F;
		v->z = fz;
		v->nx = N(P2,P0);
		v->ny = nsy;
		v->nz = N(P6,P26);
//		v->reserved = 0;
//		v->bgra = shadeMe(C1);
//		v->spec = 0;
		v->u = u1 + textureX(68.0F);
		v->v = v1 + textureY(248.0F);

		v = &vList[vc + 1];
		v->x = fx + fGroundXZ * 0.75F;
		v->y = (float)(P2 + P4) * fGroundY * 0.5F;
		v->z = fz;
		v->nx = N(P4,P2);
		v->ny = nsy;
		v->nz = N(P8,P28);
//		v->reserved = 0;
//		v->bgra = shadeMe(C3);
//		v->spec = 0;
		v->u = u1 + textureX(188.0F);
		v->v = v1 + textureY(248.0F);

		// Log triangles

		pl1[pc][0] = 0; pl1[pc][1] = 4; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 1; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 1; pl1[pc][1] = 4; pl1[pc][2] = vc + 1;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 2; pl1[pc][2] = vc + 1;
		pc++;
		vc += 2;

	} else {

		// 2 normal triangles

		pl1[pc][0] = 0;	pl1[pc][1] = 4;	pl1[pc][2] = 1;
		pc++;
		pl1[pc][0] = 1;	pl1[pc][1] = 4;	pl1[pc][2] = 2;
		pc++;

	}

	// Gen right wall triangles

	if (g1->detail > g0->detail) {

		// Generate extra center vertex

		SVertex *v = &vList[vc + 0];
		v->x = fx + fGroundXZ;
		v->y = (float)(P4 + P14) * fGroundY * 0.5F;
		v->z = fz + fGroundXZ * 0.25F;
		v->nx = N(P31,P8);
		v->ny = nsy;
		v->nz = N(P14,P4);
//		v->reserved = 0;
//		v->bgra = shadeMe(C9);
//		v->spec = 0;
		v->u = u1 + textureX(248.0F);
		v->v = v1 + textureY(188.0F);

		v = &vList[vc + 1];
		v->x = fx + fGroundXZ;
		v->y = (float)(P14 + P24) * fGroundY * 0.5F;
		v->z = fz + fGroundXZ * 0.75F;
		v->nx = N(P33,P18);
		v->ny = nsy;
		v->nz = N(P24,P14);
//		v->reserved = 0;
//		v->bgra = shadeMe(C19);
//		v->spec = 0;
		v->u = u1 + textureX(248.0F);
		v->v = v1 + textureY(68.0F);

		// Log triangles

		pl1[pc][0] = 2; pl1[pc][1] = 4; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 5; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 5; pl1[pc][1] = 4; pl1[pc][2] = vc + 1;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 8; pl1[pc][2] = vc + 1;
		pc++;
		vc += 2;

	} else {

		// 2 normal triangles

		pl1[pc][0] = 2;	pl1[pc][1] = 4;	pl1[pc][2] = 5;
		pc++;
		pl1[pc][0] = 5;	pl1[pc][1] = 4;	pl1[pc][2] = 8;
		pc++;

	}

	// Gen left wall triangles

	if (g4->detail > g0->detail) {

		// Generate extra center vertex

		SVertex *v = &vList[vc + 0];
		v->x = fx;
		v->y = (float)(P0 + P10) * fGroundY * 0.5F;
		v->z = fz + fGroundXZ * 0.25F;
		v->nx = N(P6,P41);
		v->ny = nsy;
		v->nz = N(P10,P0);
//		v->reserved = 0;
//		v->bgra = shadeMe(C5);
//		v->spec = 0;
		v->u = u1 + textureX(8.0F);
		v->v = v1 + textureY(188.0F);

		v = &vList[vc + 1];
		v->x = fx;
		v->y = (float)(P10 + P20) * fGroundY * 0.5F;
		v->z = fz + fGroundXZ * 0.75F;
		v->nx = N(P16,P43);
		v->ny = nsy;
		v->nz = N(P20,P10);
//		v->reserved = 0;
//		v->bgra = shadeMe(C15);
//		v->spec = 0;
		v->u = u1 + textureX(8.0F);
		v->v = v1 + textureY(68.0F);

		// Log triangles

		pl1[pc][0] = 4; pl1[pc][1] = 0; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 3; pl1[pc][1] = 4; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 6; pl1[pc][1] = 4; pl1[pc][2] = vc + 1;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 3; pl1[pc][2] = vc + 1;
		pc++;
		vc += 2;

	} else {

		// 2 normal triangles

		pl1[pc][0] = 3;	pl1[pc][1] = 4;	pl1[pc][2] = 0;
		pc++;
		pl1[pc][0] = 6;	pl1[pc][1] = 4;	pl1[pc][2] = 3;
		pc++;

	}

	// Gen up wall triangles

	if (g3->detail > g0->detail) {

		// Generate extra center vertex

		SVertex *v = &vList[vc + 0];
		v->x = fx + fGroundXZ * 0.25F;
		v->y = (float)(P20 + P22) * fGroundY * 0.5F;
		v->z = fz + fGroundXZ;
		v->nx = N(P22,P20);
		v->ny = nsy;
		v->nz = N(P36,P16);
//		v->reserved = 0;
//		v->bgra = shadeMe(C21);
//		v->spec = 0;
		v->u = u1 + textureX(68.0F);
		v->v = v1 + textureY(8.0F);

		v = &vList[vc + 1];
		v->x = fx + fGroundXZ * 0.75F;
		v->y = (float)(P22 + P24) * fGroundY * 0.5F;
		v->z = fz + fGroundXZ;
		v->nx = N(P24,P22);
		v->ny = nsy;
		v->nz = N(P38,P18);
//		v->reserved = 0;
//		v->bgra = shadeMe(C23);
//		v->spec = 0;
		v->u = u1 + textureX(188.0F);
		v->v = v1 + textureY(8.0F);

		// Log triangles

		pl1[pc][0] = 7; pl1[pc][1] = 4; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 6; pl1[pc][2] = vc + 0;
		pc++;
		pl1[pc][0] = 8; pl1[pc][1] = 4; pl1[pc][2] = vc + 1;
		pc++;
		pl1[pc][0] = 4; pl1[pc][1] = 7; pl1[pc][2] = vc + 1;
		pc++;
		vc += 2;

	} else {

		// 2 normal triangles

		pl1[pc][0] = 7;	pl1[pc][1] = 4;	pl1[pc][2] = 6;
		pc++;
		pl1[pc][0] = 8;	pl1[pc][1] = 4;	pl1[pc][2] = 7;
		pc++;

	}

	// Normalize normals

//	normalize(vList,vc,groundArrayShadowTexture(z,x) == FULL_GROUND_SHADOW);
	normalize(vList,vc,g0->shadowTexture == FULL_GROUND_SHADOW);

//	// Draw polygons
//
//	g3D->polyList(vList,vc,(unsigned short*)pl1,pc);

	#ifdef LEVEL_EDITOR
		if      (tileOutlineLevel == 1) outlineTile(z,x);
		else if (tileOutlineLevel == 2) outlineTile(vList,vc,(unsigned short*)pl1,pc);
	#endif

	// Cache it

//	memcpy(vertexCache[tag],vList,vc * sizeof(SVertex));
	vertexCount[tag] = vc;
	memcpy(faceCache[tag],pl1,pc * 3 * sizeof(unsigned short));
	faceCount[tag] = pc;
	vertexCacheTag[tag] = z * 256 + x;

	// Add it to render list

//	addToRenderList(vList,vc,faceCache[tag],pc);
	backClipCheck(vList,vc,faceCache[tag],pc);

}


/*

	CGround::drawTile0HW - Draw a ground tile

*/

static void	swapFloat(float *a, float *b) {
	float t = *a;
	*a = *b;
	*b = t;
}

static void	flipUVs(SVertex *v0, SVertex *v1, SVertex *v2, SVertex *v3, int i) {
	int	d;
	float	x[4], y[4];

	// Get bit selection into first four bits of index

	i = (i >> 12) & 0xf;

	// Now check for rotation

	d = i >> 2;

	if (d != 0) {
		x[0] = v0->u;
		y[0] = v0->v;
		x[1] = v1->u;
		y[1] = v1->v;
		x[2] = v3->u;
		y[2] = v3->v;
		x[3] = v2->u;
		y[3] = v2->v;
		v0->u = x[d + 0];
		v0->v = y[d + 0];
		v1->u = x[(d + 1) & 3];
		v1->v = y[(d + 1) & 3];
		v2->u = x[(d + 3) & 3];
		v2->v = y[(d + 3) & 3];
		v3->u = x[(d + 2) & 3];
		v3->v = y[(d + 2) & 3];
	}

	// Check for flipping X axis

	if (i & 2) {
		swapFloat(&v0->u,&v1->u);
		swapFloat(&v0->v,&v1->v);
		swapFloat(&v3->u,&v2->u);
		swapFloat(&v3->v,&v2->v);
	}

	// Check for flipping Y axis

	if (i & 1) {
		swapFloat(&v0->u,&v2->u);
		swapFloat(&v0->v,&v2->v);
		swapFloat(&v1->u,&v3->u);
		swapFloat(&v1->v,&v3->v);
	}

}

static void	setRotatedUVs(SVertex *vList, float *uo, float *vo, int i) {

	SVertex *v0 = vList + 0;
	SVertex *v1 = vList + 1;
	SVertex *v2 = vList + 2;
	SVertex *v3 = vList + 3;

	// Set initial unrotated indices

	if (textureSizeFlag == 256) {
		v0->u =   0.0f + 0.025f;
		v0->v = 256.0f - 0.025f;
		v1->u = 256.0f - 0.025f;
		v1->v = 256.0f - 0.025f;
		v2->u =   0.0f + 0.025f;
		v2->v =   0.0f + 0.025f;
		v3->u = 256.0f - 0.025f;
		v3->v =   0.0f + 0.025f;
	} else {
		if (gSit->fileVersion == 1) {
			v0->u =   2.0f;
			v0->v = 254.0f;
			v1->u = 254.0f;
			v1->v = 254.0f;
			v2->u =   2.0f;
			v2->v =   2.0f;
			v3->u = 254.0f;
			v3->v =   2.0f;
		} else {
			v0->u =   8.0f;
			v0->v = 248.0f;
			v1->u = 248.0f;
			v1->v = 248.0f;
			v2->u =   8.0f;
			v2->v =   8.0f;
			v3->u = 248.0f;
			v3->v =   8.0f;
		}
	}

	// Perform rotation

	flipUVs(v0,v1,v2,v3,i);

	// Scale and add offset

	float u = *uo;
	float v = *vo;

	v0->u = u + textureX(v0->u);
	v0->v = v + textureY(v0->v);
	v1->u = u + textureX(v1->u);
	v1->v = v + textureY(v1->v);
	v2->u = u + textureX(v2->u);
	v2->v = v + textureY(v2->v);
	v3->u = u + textureX(v3->u);
	v3->v = v + textureY(v3->v);

}

static unsigned short	pl0[32][3];

void	CGround::drawTile0HW(int x,int z) {
//	int	baseX,baseZ;
	groundStruct	*g0,*g1,*g2,*g3,*g4,*g5,*g6,*g8;

//	// Compute base coordinates
//
//	baseZ = (z - zp + groundVisZ) & maskZ;
//	baseX = (x - xp + groundVisX) & maskX;
//
//	// Get ground coordinates
//
//	gv0 = meshIndex(baseZ,baseX);
//	gv1 = meshIndex(baseZ,baseX + 1);
//	gv2 = meshIndex(baseZ + 1,baseX + 1);
//	gv3 = meshIndex(baseZ + 1,baseX);
//
//	// Perform quick vis check
//
//	if ((worldCode[gv0] & worldCode[gv1] & worldCode[gv2] & worldCode[gv3]) != 0) {
//		return;
//	}
//
//	// Turn on HW clipper if necessary
//
//	if (((worldCode[gv0] | worldCode[gv1] | worldCode[gv2] | worldCode[gv3]) & 0x10) != 0) {
//		g3D->enableClipping();
//	} else {
//		g3D->disableClipping();
//	}

	// Check if we're cached

	int	tag = (z & tagMask) * cacheSize + (x & tagMask);
	if (vertexCacheTag[tag] == z * 256 + x) {
//		g3D->polyList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
//		addToRenderList(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
		backClipCheck(vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag]);
		return;
	}

	// Build into cache

	SVertex *vList = vertexCache[tag];

	// Get four corner points

	g0 = &groundArray[z * maxGroundX + x];
	g1 = &groundArray[z * maxGroundX + ((x + 1) & maskX)];
	g2 = &groundArray[((z + 1) & maskZ) * maxGroundX + ((x + 1) & maskX)];
	g3 = &groundArray[((z + 1) & maskZ) * maxGroundX + x];

	// And two other sides

	g4 = &groundArray[z * maxGroundX + ((x - 1) & maskX)];
	g5 = &groundArray[((z - 1) & maskZ) * maxGroundX + x];

	// And extra corners

	g6 = &groundArray[((z - 1) & maskZ) * maxGroundX + ((x + 1) & maskX)];
	g8 = &groundArray[((z + 1) & maskZ) * maxGroundX + ((x - 1) & maskX)];

	// Make floating point versions of coordinates

	float	fx = (float)x * fGroundXZ;
	float	fz = (float)z * fGroundXZ;

	if ((x < groundVisX) && (xp > 256 - groundVisX)) fx += 256.0F * 32.0F;
	if ((x > 256 - groundVisX) && (xp < groundVisX)) fx -= 256.0F * 32.0F;
	if ((z < groundVisZ) && (zp > 256 - groundVisZ)) fz += 256.0F * 32.0F;
	if ((z > 256 - groundVisX) && (zp < groundVisX)) fz -= 256.0F * 32.0F;

	// Compute texture u1,v1

	float	u1,v1;
#ifdef WINCE
	int	tex = selectTexture(x,z);
	u1 = (float)(tex & 0x1f) / 32.0F;
	v1 = (float)(tex / 32) / 32.0F;
#else
	u1 = 0.0F;
	v1 = 0.0F;
#endif	

	// Compute 4 corner points

	vList[0].x = fx;
	vList[0].y = (float)P0 * fGroundY;
	vList[0].z = fz;
	vList[0].nx = N(P1,P40);
	vList[0].ny = nsy;
	vList[0].nz = N(P5,P25);
//	vList[0].reserved = 0;
//	vList[0].bgra = shadeMe(C0);
//	vList[0].spec = 0;
	vList[0].u = u1 + textureX(8.0F);
	vList[0].v = v1 + textureY(248.0F);

	vList[1].x = fx + fGroundXZ;
	vList[1].y = (float)P4 * fGroundY;
	vList[1].z = fz;
	vList[1].nx = N(P30,P3);
	vList[1].ny = nsy;
	vList[1].nz = N(P9,P29);
//	vList[1].reserved = 0;
//	vList[1].bgra = shadeMe(C4);
//	vList[1].spec = 0;
	vList[1].u = u1 + textureX(248.0F);
	vList[1].v = v1 + textureY(248.0F);

	vList[2].x = fx;
	vList[2].y = (float)P20 * fGroundY;
	vList[2].z = fz + fGroundXZ;
	vList[2].nx = N(P21,P44);
	vList[2].ny = nsy;
	vList[2].nz = N(P35,P15);
//	vList[2].reserved = 0;
//	vList[2].bgra = shadeMe(C20);
//	vList[2].spec = 0;
	vList[2].u = u1 + textureX(8.0F);
	vList[2].v = v1 + textureY(8.0F);

	vList[3].x = fx + fGroundXZ;
	vList[3].y = (float)P24 * fGroundY;
	vList[3].z = fz + fGroundXZ;
	vList[3].nx = N(P34,P23);
	vList[3].ny = nsy;
	vList[3].nz = N(P39,P19);
//	vList[3].reserved = 0;
//	vList[3].bgra = shadeMe(C24);
//	vList[3].spec = 0;
	vList[3].u = u1 + textureX(248.0F);
	vList[3].v = v1 + textureY(8.0F);

#ifndef WINCE
	if (gSit->fileVersion < 3) {  // MTM/MTM2
		setRotatedUVs(vList,&u1,&v1,groundArrayTexture(z,x));
	}
#endif

	// Reset poly counter

	int	pc = 0;
	int	vc = 4;

	// Check if we need to vary the resolution

	if ((g4->detail > g0->detail) || (g5->detail > g0->detail) || (g1->detail > g0->detail) || (g3->detail > g0->detail)) {

		// Rotate point 4 in middle

		vList[4].x = fx + fGroundXZ * 0.5F;
		vList[4].y = (float)P12 * fGroundY;
		vList[4].z = fz + fGroundXZ * 0.5F;
		vList[4].nx = N(P13,P11);
		vList[4].ny = nsy;
		vList[4].nz = N(P17,P7);
//		vList[4].reserved = 0;
//		vList[4].bgra = shadeMe(C12);
//		vList[4].spec = 0;
		vList[4].u = u1 + textureX(128.0F);
		vList[4].v = v1 + textureY(128.0F);

		// Check lower wall

		if (g5->detail > g0->detail) {

			// Make new point

			SVertex *v = &vList[vc];
			v->x = fx + fGroundXZ * 0.5F;
			v->y = (float)P2 * fGroundY;
			v->z = fz;
			v->nx = N(P3,P1);
			v->ny = nsy;
			v->nz = N(P7,P27);
//			v->reserved = 0;
//			v->bgra = shadeMe(C2);
//			v->spec = 0;
			v->u = u1 + textureX(128.0F);
			v->v = v1 + textureY(248.0F);

			// Add 2 polys

			pl0[pc][0] = 0; pl0[pc][1] = 4; pl0[pc][2] = vc;
			pc++;
			pl0[pc][0] = 4; pl0[pc][1] = 1; pl0[pc][2] = vc;
			pc++;
			vc++;

		} else {

			// Add one poly

			pl0[pc][0] = 0; pl0[pc][1] = 4; pl0[pc][2] = 1;
			pc++;

		}

		// Check right wall

		if (g1->detail > g0->detail) {

			// Make new point

			SVertex *v = &vList[vc];
			v->x = fx + fGroundXZ;
			v->y = (float)P14 * fGroundY;
			v->z = fz + fGroundXZ * 0.5F;
			v->nx = N(P31,P8);
			v->ny = nsy;
			v->nz = N(P19,P9);
//			v->reserved = 0;
//			v->bgra = shadeMe(C14);
//			v->spec = 0;
			v->u = u1 + textureX(248.0F);
			v->v = v1 + textureY(128.0F);

			// Add 2 polys

			pl0[pc][0] = 1; pl0[pc][1] = 4; pl0[pc][2] = vc;
			pc++;
			pl0[pc][0] = 4; pl0[pc][1] = 3; pl0[pc][2] = vc;
			pc++;
			vc++;

		} else {

			// Add one poly

			pl0[pc][0] = 1; pl0[pc][1] = 4; pl0[pc][2] = 3;
			pc++;

		}

		// Check top wall

		if (g3->detail > g0->detail) {

			// Make new point

			SVertex *v = &vList[vc];
			v->x = fx + fGroundXZ * 0.5F;
			v->y = (float)P22 * fGroundY;
			v->z = fz + fGroundXZ;
			v->nx = N(P23,P21);
			v->ny = nsy;
			v->nz = N(P37,P17);
//			v->reserved = 0;
//			v->bgra = shadeMe(C22);
//			v->spec = 0;
			v->u = u1 + textureX(128.0F);
			v->v = v1 + textureY(8.0F);

			// Add 2 polys

			pl0[pc][0] = 4; pl0[pc][1] = 2; pl0[pc][2] = vc;
			pc++;
			pl0[pc][0] = 3; pl0[pc][1] = 4; pl0[pc][2] = vc;
			pc++;
			vc++;

		} else {

			// Add one poly

			pl0[pc][0] = 3; pl0[pc][1] = 4; pl0[pc][2] = 2;
			pc++;

		}

		// Check left wall

		if (g4->detail > g0->detail) {

			// Make new point

			SVertex *v = &vList[vc];
			v->x = fx;
			v->y = (float)P10 * fGroundY;
			v->z = fz + fGroundXZ * 0.5F;
			v->nx = N(P11,P42);
			v->ny = nsy;
			v->nz = N(P15,P5);
//			v->reserved = 0;
//			v->bgra = shadeMe(C10);
//			v->spec = 0;
			v->u = u1 + textureX(8.0F);
			v->v = v1 + textureY(128.0F);

			// Add 2 polys

			pl0[pc][0] = 2; pl0[pc][1] = 4; pl0[pc][2] = vc;
			pc++;
			pl0[pc][0] = 4; pl0[pc][1] = 0; pl0[pc][2] = vc;
			pc++;
			vc++;

		} else {

			// Add one poly

			pl0[pc][0] = 2; pl0[pc][1] = 4; pl0[pc][2] = 0;
			pc++;

		}

	} else {

		// Draw tiles, culling in 2D

		if ((x & 1) == (z & 1)) {

			// Add 2 polys

			pl0[pc][0] = 0; pl0[pc][1] = 3; pl0[pc][2] = 1;
			pc++;
			pl0[pc][0] = 0; pl0[pc][1] = 2; pl0[pc][2] = 3;
			pc++;

		} else {

			// Add 2 polys

			pl0[pc][0] = 0; pl0[pc][1] = 2; pl0[pc][2] = 1;
			pc++;
			pl0[pc][0] = 2; pl0[pc][1] = 3; pl0[pc][2] = 1;
			pc++;

		}

	}

	// Normalize normals

//	normalize(vList,vc,groundArrayShadowTexture(z,x) == FULL_GROUND_SHADOW);
	normalize(vList,vc,g0->shadowTexture == FULL_GROUND_SHADOW);

	#ifdef LEVEL_EDITOR
		if      (tileOutlineLevel == 1) outlineTile(z,x);
		else if (tileOutlineLevel == 2) outlineTile(vList,vc,(unsigned short*)pl0,pc);
	#endif

	// Cache it

//	memcpy(vertexCache[tag],vList,vc * sizeof(SVertex));
	vertexCount[tag] = vc;
	memcpy(faceCache[tag],pl0,pc * 3 * sizeof(unsigned short));
	faceCount[tag] = pc;
	vertexCacheTag[tag] = z * 256 + x;

	// Add to render list

//	addToRenderList(vList,vc,faceCache[tag],pc);
	backClipCheck(vList,vc,faceCache[tag],pc);

}


/*

	CGround::setTileDetail - Set mesh density of tile

*/

static void	invalidate(int z,int x) {
	int	tag = (z & tagMask) * cacheSize + (x & tagMask);
	vertexCacheTag[tag] = -1;
	vegCacheTag[tag] = -1;
}

//void	CGround::setTileDetail(int x,int z,int d) {
//
//	// Scale based on this
//
//	x = x & maskX;
//	z = z & maskZ;
//
//	groundStruct *g = &groundArray[z * maxGroundX + x];
//
//	//!TEST! Reset mesh to minimum detail
//
//	if (minDetailSwitch) {
//		g->detail = 0;
//		return;
//	}
//
//	if (d < maxDetailRadius * maxDetailRadius) {
//		g->detail = 2;
//	} else if (d < medDetailRadius * medDetailRadius) {
//		g->detail = 1;
//	} else {
//		g->detail = 0;
//	}
//
//	if (gView->viewmode == VIEW_RACE) {
//		g->detail = 2;
//	}
//
//	if (g->detail == 2) {
//		if (detailCount < MAX_DETAIL_TILES) {
//			detailList[detailCount] = z * 256 + x;
//			detailCount++;
//		}
//	}
//
//	// Check for detail change, and if so, invalidate cache
//
//	if (g->detail != g->lastDetail) {
//		g->lastDetail = g->detail;
//		// Invalidate mesh and connecting meshes
//		invalidate(z,x);
//		invalidate(z,x + 1);
//		invalidate(z,x - 1);
//		invalidate(z + 1,x);
//		invalidate(z - 1,x);
//	}
//
//}

/*

	CGround::checkTile - Check if tile is vis, and if so, add to sort list

*/

static int	visTileCount;
#ifdef WINCE
static unsigned int	visTileList[1600];
#else
static unsigned int	visTileList[7000];
#endif

//void	CGround::checkTile(int x,int z) {
//	int	xx,zz,d;
//
//	//!KLUDGE! Bail on too many tiles
//
//#ifdef WINCE
//	if (visTileCount >= 1600) return;
//#else
//	if (visTileCount >= 7000) return;
//#endif
//
//	// Perform rotational trivial rejection
//
//	xx = x - xp;
//	zz = z - zp;
//	d = xx * xx + zz * zz;
//	if (d > groundVisXZSquared) return;
//
//	int	baseX,baseZ;
//
//	// Compute base coordinates
//
//	baseZ = (z - zp + groundVisZ) & 0xff;
//	baseX = (x - xp + groundVisX) & 0xff;
//
//	// Get ground coordinates
//
////	gv0 = meshIndex(baseZ,baseX);
//	gv0 = baseZ * meshStride + baseX;
//	gv1 = gv0 + 1;
//	gv2 = gv0 + meshStride + 1;
//	gv3 = gv0 + meshStride;
//
//	// Perform quick vis check
//
//	if ((worldCode[gv0] & worldCode[gv1] & worldCode[gv2] & worldCode[gv3]) != 0) {
//		return;
//	}
//
//	// Mask values
//
//	x = x & 0xff;
//	z = z & 0xff;
//
//	// Add tile and texture to vis list
//
//	int	i;
//#ifndef WINCE
//	i = selectTexture(x,z);
//	i = i << 16;
//	i = i | (z << 8) | x;
//#else
//	i = (z << 8) | x;
//#endif
//	visTileList[visTileCount] = i;
//	visTileCount++;
//
//	// Set its detail level
//
//	groundStruct *g = &groundArray[z * maxGroundX + x];
//
//	if (d < maxDetailSq) {
//		g->detail = 2;
//	} else if (d < medDetailSq) {
//		g->detail = 1;
//	} else {
//		g->detail = 0;
//	}
//
//	if (gView->viewmode == VIEW_RACE) {
//		g->detail = 2;
//	}
//
//	if (g->detail == 2) {
//		if (detailCount < MAX_DETAIL_TILES) {
//			detailList[detailCount] = z * 256 + x;
//			detailCount++;
//		}
//	}
//
//	// Check for detail change, and if so, invalidate cache
//
//	if (g->detail != g->lastDetail) {
//		g->lastDetail = g->detail;
//		// Invalidate mesh and connecting meshes
//		invalidate(z,x);
//		invalidate(z,x + 1);
//		invalidate(z,x - 1);
//		invalidate(z + 1,x);
//		invalidate(z - 1,x);
//	}
//
//}


/*

	CGround::drawTheGround - Draw the actual ground.  Points must be 
	                         rotated first

*/

static int	sortTest(const void *arg1,const void *arg2) {
	int	*i = (int*)arg1;
	int	*j = (int*)arg2;
	if (*i < *j) {
		return(1);
	} else if (*i > *j) {
		return(-1);
	}
	return(0);
}

void	CGround::drawTheGround() {
	int	x,z;
	int	x1,z1,x2,z2;

	// Figure out visible extents

	x1 = -groundVisX;
	if (minDrawX > x1) x1 = minDrawX;

	x2 = groundVisX;
	if (maxDrawX < x2) x2 = maxDrawX;

	z1 = -groundVisZ;
	if (minDrawZ > z1) z1 = minDrawZ;

	z2 = groundVisZ;
	if (maxDrawZ < z2) z2 = maxDrawZ;

	// If in level editor, whack the tile cache so that altitude
	// changes have an immediate effect

#ifdef LEVEL_EDITOR
	if (gEditor->on()) {
		memset(vertexCacheTag,-1,sizeof(vertexCacheTag));
	}
#endif

	// Reset detail counts
	
	detailCount = 0;

	// Reset last texture drawn

	lastTexture = -1;

	// Build list of visible tiles and set their detail level

	visTileCount = 0;

	x1 += xp;
	z1 += zp;
	x2 += xp;
	z2 += zp;

	PROFILE_ENTER(checkTiles);
	for (z = z1; z <= z2; z++) {
		for (x = x1; x <= x2; x++) {
//			checkTile(x,z);

			int	xx,zz,d;

			//!KLUDGE! Bail on too many tiles

			#ifdef WINCE
			if (visTileCount >= 1600) continue;
			#else
			if (visTileCount >= 7000) continue;
			#endif

			// Perform rotational trivial rejection

			xx = x - xp;
			zz = z - zp;
			d = xx * xx + zz * zz;
//			if (d > groundVisXZSquared) continue;
			if (d >= groundVisXZSquared) continue;

			int	x2 = x - viewTargetXP;
			int	z2 = z - viewTargetZP;
			int	d2 = x2 * x2 + z2 * z2;

			int	baseX,baseZ;

			// Compute base coordinates

			baseZ = (z - zp + groundVisZ) & 0xff;
			baseX = (x - xp + groundVisX) & 0xff;

			// Get ground coordinates

			gv0 = baseZ * meshStride + baseX;
			gv1 = gv0 + 1;
			gv2 = gv0 + meshStride + 1;
			gv3 = gv0 + meshStride;

			// Perform quick vis check

			if ((worldCode[gv0] & worldCode[gv1] & worldCode[gv2] & worldCode[gv3]) != 0) {
				continue;
			}

			// Mask values

			xx = x & 0xff;
			zz = z & 0xff;

			// Add tile and texture to vis list

			int	i;
			#ifndef WINCE
			i = selectTexture(xx,zz);
			i = i << 16;
			i = i | (zz << 8) | xx;
			#else
			i = ((int)(groundArray[zz * maxGroundX + xx].texture) << 16) | (zz << 8) | xx;
			#endif
			visTileList[visTileCount] = i;
			visTileCount++;

			// Set its detail level

			groundStruct *g = &groundArray[zz * maxGroundX + xx];

			if (d2 < maxDetailSq) {
				g->detail = 2;
			} else if (d2 < medDetailSq) {
				g->detail = 1;
			} else {
				g->detail = 0;
			}

			#ifdef LEVEL_EDITOR
			if (gEditor->on() && minDetailSwitch) {
				g->detail = 0;
			}
			#endif

			if (gSit->fileVersion < 3) {  // MTM/MTM2
				g->detail = 0;
			}

			if (g->detail == 2) {
				if (detailCount < MAX_DETAIL_TILES) {
					detailList[detailCount] = zz * 256 + xx;
					detailCount++;
				}
			}

			// Check for invalidation of border tiles

			if (x > 256 - groundVisX) {
				g->lastDetail = -1;
			}
			if (x < groundVisX) {
				g->lastDetail = -1;
			}
			if (z > 256 - groundVisZ) {
				g->lastDetail = -1;
			}
			if (z < groundVisZ) {
				g->lastDetail = -1;
			}

			// Check for detail change, and if so, invalidate cache

			if (g->detail != g->lastDetail) {
				g->lastDetail = g->detail;
				// Invalidate mesh and connecting meshes
				invalidate(zz,xx);
				invalidate(zz,xx + 1);
				invalidate(zz,xx - 1);
				invalidate(zz + 1,xx);
				invalidate(zz - 1,xx);
			}

		}
	}
	PROFILE_LEAVE(checkTiles);

	// Sort them

#ifndef WINCE
	PROFILE_ENTER(qsortTiles);
	qsort((void*)visTileList,visTileCount,sizeof(int),sortTest);
	PROFILE_LEAVE(qsortTiles);
#endif

	// Reset render list

	clearRenderList();

#ifdef WINCE

	// Select global texture on Dreamcast

	g3D->texture(&globalTexture);

#endif

	// Select 2nd texture for multitexture routine

	if (useMultiTexture) {
		g3D->texture(&detailTexture);
		int	handle2 = g3D->getTextureHandle();
		g3D->selectTextureByHandle(handle2,1);
	}

	// Render them in order

	int	i,t;
	for (i = 0; i < visTileCount; i++) {
		x = visTileList[i] & 0xff;
		z = (visTileList[i] >> 8) & 0xff;
		#ifndef WINCE
		t = (visTileList[i] >> 16);
		if (t != lastTexture) {
			flushRenderList();
			lastTexture = t;
			textureList->select(t);
		}
		#endif
//		drawTile(x,z);
		t = groundArray[z * 256 + x].detail;
		if (t == 0) {
			drawTile0HW(x,z);
		} else if (t == 1) {
			drawTile1HW(x,z);
		} else {
			drawTile2HW(x,z);
		}
	}

	// Draw remaining meshes

	flushRenderList();
	renderClipList();

	// Draw detail texture only if turned on

	if (APImode && (gDrawDetailTexture && detailTexture.name[0] != 0) && (!useMultiTexture)) {

		// Render detail texture

		g3D->texture(&detailTexture);
		g3D->enableBlend();
		g3D->setTextureClamp(0,0);

		for (i = 0; i < detailCount; i++) {
			int	x = detailList[i] & 0xff;
			int	z = (detailList[i] >> 8) & 0xff;
			int	tag = (z & tagMask) * cacheSize + (x & tagMask);
			if (clipped[tag]) {
				clipDetailList((SD3DLVertex*)vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag],x,z);
			} else {
				addToDetailList((SD3DLVertex*)vertexCache[tag],vertexCount[tag],faceCache[tag],faceCount[tag],x,z);
			}
		}
		renderDetailList();

		g3D->disableBlend();

	}

	// Turn off 2nd texture

	if (useMultiTexture) {
		g3D->selectTextureByHandle(0,1);
	}

}


/*

	CGround::renderScrub - Render scrub grass

*/

void	CGround::renderScrub() {
	int	i,j;

#ifdef WINCE
	if ((gWeather->getTime() == TOD_NIGHT) || (gWeather->getTime() == TOD_PITCH_BLACK)) {
		return;
	}
	if (gRace->isSplitScreenMode()) return;
#endif

	float	minPixHeight = 2.0F;
	if (gScrubCheat) {
		minPixHeight = 1.0F;
	}
	const float	kMinPlusOne = minPixHeight + 1.0F;

	// Draw grass texture

	if (1) {

		int	lightValue = (int)(255.0F * gWeather->getLightScalar());
		lightValue |= (lightValue << 16) | (lightValue << 8);

		// Setup view

		g3D->setOrigin(vzero);

		// Render grass

		g3D->texture(&grassTexture);
		g3D->enableBlend();
		g3D->setTextureClamp(0,0);

		clearRenderList();

		float	*mat = g3D->getOrthoMatrix();

		const float	fogMax = g3D->getFogMax();

		for (i = 0; i < visTileCount; i++) {
		
			// Get tile information and bail on SCRUB_NONE

			int	x = visTileList[i] & 0xff;
			int	z = (visTileList[i] >> 8) & 0xff;
			int	scrubType = gTextureList->getScrubType(visTileList[i] >> 16);
			if (scrubType == SCRUB_NONE) continue;
			if ((scrubType < 0) || (scrubType > 3)) {
				GTFO("Bad scrub type : %d on tile : %d,%d,%x",scrubType,x,z,visTileList[i]);
			}

			// Get vertex array base coordinate from cache array

			int	tag = (z & tagMask) * cacheSize + (x & tagMask);
			SVertex *s = vertexCache[tag];

			// Check pixel height of tile and bail if too small

			float	h = g3D->getPixelHeight(1.0F,&s->x);
			if (h < minPixHeight) continue;

			// Get modulus location

			int	lx = x & (kVegRepeat - 1);
			int	lz = z & (kVegRepeat - 1);

			// Compute count based on scrub type

			int	count = 1 << scrubType;
			if (gScrubCheat) {
				count *= 4;
				if (count > kMaxScrub) count = kMaxScrub;
			}

			// Check if height cache is invalid

			if (vegCacheTag[tag] != z * 256 + x) {

				// Validate the cache

				vegCacheTag[tag] = tag;

				// Compute heights

				for (j = 0; j < count; j++) {
					CVector	pos;
					pos.x = (float)x * 32.0F + vegRandX[lz][lx][j];
					pos.z = (float)z * 32.0F + vegRandZ[lz][lx][j];
					vegCacheHeight[tag][j] = fgroundHeight(pos);
				}

			}

			// Run through density patterns

			for (j = 0; j < count; j++) {

				// Create a vector with the position

				//!SPEED! Use float instead of CVector so
				//	  that DC compiler will use registers
				
				CVector	pos;
				pos.x = (float)x * 32.0F + vegRandX[lz][lx][j];
				pos.y = vegCacheHeight[tag][j];
				pos.z = (float)z * 32.0F + vegRandZ[lz][lx][j];

				// Bail under water

				if (pos.y <= fWaterHeight) continue;

				// Check if visible

				float	zp = g3D->rotateZ(&pos.x);
				if (zp < 1.0F) continue;
				if (zp > fogMax) continue;

				// Check if we overflowed list

				if ((vListCount > maxVertexCount - 4) || (vPolyCount > maxPolyCount - 2)) {
					g3D->polyList((SD3DLVertex*)vList,vListCount,vPolyList,vPolyCount);
					vListCount = 0;
					vPolyCount = 0;
				}

				// Build verticies

				SD3DLVertex *v = (SD3DLVertex*)&vList[vListCount];

				const float	sizeScalarX = vegRandSize[lz][lx][j];
				const float	sizeScalarY = 2.0F * sizeScalarX;

				int	val = 0xff;
				if (h < kMinPlusOne) {
					val = (int)(255.0F * h - minPixHeight * 255.0F);
				}

				const int bgra = (val << 24) | lightValue;

				float	du = 0.0F;
				float	dv = 0.0F;
				int	tp = vegRandType[lz][lx][j];
				if (tp & 1) {
					du = 0.5F;
				}
				if (tp & 2) {
					dv = 0.5F;
				}

				// Render

				v->x = pos.x + sizeScalarX * mat[0] + sizeScalarY * mat[1];
				v->y = pos.y + sizeScalarX * mat[4] + sizeScalarY * mat[5];
				v->z = pos.z + sizeScalarX * mat[8] + sizeScalarY * mat[9];
				v->reserved = 0;
				v->bgra = bgra;
				v->spec = 0;
				v->u = 124.0F / 256.0F + du;
				v->v = 4.0F / 256.0F + dv;
				v++;

				v->x = pos.x - sizeScalarX * mat[0] + sizeScalarY * mat[1];
				v->y = pos.y - sizeScalarX * mat[4] + sizeScalarY * mat[5];
				v->z = pos.z - sizeScalarX * mat[8] + sizeScalarY * mat[9];
				v->reserved = 0;
				v->bgra = bgra;
				v->spec = 0;
				v->u = 4.0F / 256.0F + du;
				v->v = 4.0F / 256.0F + dv;
				v++;

				v->x = pos.x - sizeScalarX * mat[0];
				v->y = pos.y - sizeScalarX * mat[4];
				v->z = pos.z - sizeScalarX * mat[8];
				v->reserved = 0;
				v->bgra = bgra;
				v->spec = 0;
				v->u = 4.0F / 256.0F + du;
				v->v = 124.0F / 256.0F + dv;
				v++;

				v->x = pos.x + sizeScalarX * mat[0];
				v->y = pos.y + sizeScalarX * mat[4];
				v->z = pos.z + sizeScalarX * mat[8];
				v->reserved = 0;
				v->bgra = bgra;
				v->spec = 0;
				v->u = 124.0F / 256.0F + du;
				v->v = 124.0F / 256.0F + dv;

				unsigned short	*f = &vPolyList[vPolyCount * 3];

				f[0] = 0 + vListCount;
				f[1] = 2 + vListCount;
				f[2] = 1 + vListCount;
				f[3] = 0 + vListCount;
				f[4] = 3 + vListCount;
				f[5] = 2 + vListCount;

				vListCount += 4;
				vPolyCount += 2;

			}

		}

		if ((vListCount > 3) && (vPolyCount > 0)) {
			g3D->polyList((SD3DLVertex*)vList,vListCount,vPolyList,vPolyCount);
		}

		g3D->disableBlend();

	}

}


///*
//
//	CGround::setLightForRendering - Setup light for rendering
//
//*/
//
//void	CGround::setLightForRendering() {
//
//	// Setup light source and ambient light
//
//	gSit->setupLight();
//
//}


/*

	CGround::computeGridX - Compute grid location in X direction

*/

int	CGround::computeGridX(int x) {
	int	r;
	r = x & (groundXZ * 256 * maxGroundX - 1);
	r = (r / (groundXZ * 256)) & maskX;
	return(r);
}


/*

	CGround::computeGridZ - Compute grid location in Z direction

*/

int	CGround::computeGridZ(int z) {
	int	r;
	r = z & (groundXZ * 256 * maxGroundZ - 1);
	r = (r / (groundXZ * 256)) & maskZ;
	return(r);
}

/*

	CGround::computeGridDeltaX - Compute wrapping grid X coord

*/

int	CGround::computeGridDeltaX(int x1,int x2) {
	signed char	a,b,r;
	a = x1;
	b = x2;
	r = ((a - b) << 1) >> 1;
	return((int)r);
}

/*

	CGround::computeGridDeltaZ - Compute wrapping grid Z coord

*/

int	CGround::computeGridDeltaZ(int z1,int z2) {
	signed char	a,b,r;
	a = z1;
	b = z2;
	r = ((a - b) << 1) >> 1;
	return((int)r);
}

/*

	CGround::render - Render ground

*/

//#ifdef WINCE
//extern void	APIDLLbeginVolume();
//extern void	APIDLLendVolume();
//#endif

void	CGround::render() {
	point	p;
	CVector	vp;

	// Setup squares

	maxDetailSq = maxDetailRadius * maxDetailRadius;
	medDetailSq = medDetailRadius * medDetailRadius;

	// Process lights

	processLights();

	// Clamp textures because of mip-mapping

	g3D->setTextureClamp(1,1);

	// Set origin so point rotation will be ABS

	g3D->setOrigin(vzero);

	// Set diffuse lighting for ground

	g3D->setLightConstants(1.0,0.0,1.0);

	// Make sure clipper is off

	g3D->disableClipping();

	// Check for toggling spline mesh on/off

#ifdef LEVEL_EDITOR
	if (gEditor->on() && gKey->debounce(KEY_F2)) {
		minDetailSwitch = 1 - minDetailSwitch;
	}
#endif

//	// Check for adjusting detail radii
//
//	if (gKey->pressedShift() && gKey->debounce(KEY_1)) {
//		setMaxDetailRadius(getMaxDetailRadius() - 1);
//	}
//	if (gKey->pressedShift() && gKey->debounce(KEY_2)) {
//		setMaxDetailRadius(getMaxDetailRadius() + 1);
//	}
//	if (gKey->pressedShift() && gKey->debounce(KEY_3)) {
//		setMedDetailRadius(getMedDetailRadius() - 1);
//	}
//	if (gKey->pressedShift() && gKey->debounce(KEY_4)) {
//		setMedDetailRadius(getMedDetailRadius() + 1);
//	}

//	// Init light for rendering
//
//	setLightForRendering();

	// Compute grid view location

	vp = g3D->getViewPosition();
	vp.cvtToPoint(&p);

	// Figure out eye location

	xp = computeGridX(p.x);
	zp = computeGridZ(p.z);

	// Figure out view target

#ifdef LEVEL_EDITOR
	if (gEditor->on()) {
		if (gEditor->getCurrentCamera() == EDITOR_SLEWCAM) {
			viewTargetX = vp.x;
			viewTargetZ = vp.z;
			viewTargetXP = xp;
			viewTargetZP = zp;
		} else {
			CVector editPos;
			p = gEditor->getEditPos();
			editPos.cvtFromPoint(&p);
			viewTargetX = editPos.x;
			viewTargetZ = editPos.z;
			viewTargetXP = computeGridX(p.x);
			viewTargetZP = computeGridX(p.z);
		}
	} else
#endif
	{
		viewTargetX = gView->vehicleCamera->wPos.x;
		viewTargetZ = gView->vehicleCamera->wPos.z;
		gView->vehicleCamera->wPos.cvtToPoint(&p);
		viewTargetXP = computeGridX(p.x);
		viewTargetZP = computeGridX(p.z);
	}

	// Rotate ground points

	PROFILE_ENTER(rotateGround);
	rotateGround();
	PROFILE_LEAVE(rotateGround);

	// Render mesh

	PROFILE_ENTER(drawTheGround);
	drawTheGround();
	PROFILE_LEAVE(drawTheGround);

//#ifdef WINCE
//
//	// Render stencil shadows
//
//	APIDLLbeginVolume();
//	drawVehicleStencilShadows();
//	APIDLLendVolume();
//
//#endif // WINCE

}

/*

	CGround::getMesh - Return mesh for given tile

*/

int	CGround::getMesh(int x,int z,void *vl,int *vc,unsigned short *pl,int *pc) {
	int	tag = (z & tagMask) * cacheSize + (x & tagMask);
	if (vertexCacheTag[tag] != z * 256 + x) {
		return(0);
	}
	*vc = vertexCount[tag];
	*pc = faceCount[tag];
	memcpy(vl,vertexCache[tag],*vc * sizeof(SD3DLVertex));
	memcpy(pl,faceCache[tag],*pc * 3 * sizeof(unsigned short));
	return(1);
}


/*

	CGround::fgroundHeight - Return height over ground point

*/

float	CGround::fgroundHeight(const CVector &p) {

//	PROFILE_BLOCK(fgroundHeight);

	int	x1,z1;
	float	y0,y1,y2,y3;
	float	xf,zf;
	int	xp,zp;
	float	h;

	// Compute location and fractional location

	xp = ((int)p.x) / 8;
	zp = ((int)p.z) / 8;
	xf = p.x * 0.125F - xp;
	zf = p.z * 0.125F - zp;
	x1 = (xp / 4) & 0xff;
	z1 = (zp / 4) & 0xff;

	// Get quadrant tile pointers

	groundStruct	*g0,*g1,*g2,*g3;

	// Get heights for location

	int	tile = (xp & 3) + 4 * (zp & 3);

	switch(tile) {
		case 0 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][0]);
			y1 = (float)((int)g0->y[0][1]);
			y2 = (float)((int)g0->y[1][1]);
			y3 = (float)((int)g0->y[1][0]);
			break;
		case 1 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][1]);
			y1 = (float)((int)g0->y[0][2]);
			y2 = (float)((int)g0->y[1][2]);
			y3 = (float)((int)g0->y[1][1]);
			break;
		case 2 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][2]);
			y1 = (float)((int)g0->y[0][3]);
			y2 = (float)((int)g0->y[1][3]);
			y3 = (float)((int)g0->y[1][2]);
			break;
		case 3 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[0][3]);
			y1 = (float)((int)g1->y[0][0]);
			y2 = (float)((int)g1->y[1][0]);
			y3 = (float)((int)g0->y[1][3]);
			break;
		case 4 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][0]);
			y1 = (float)((int)g0->y[1][1]);
			y2 = (float)((int)g0->y[2][1]);
			y3 = (float)((int)g0->y[2][0]);
			break;
		case 5 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][1]);
			y1 = (float)((int)g0->y[1][2]);
			y2 = (float)((int)g0->y[2][2]);
			y3 = (float)((int)g0->y[2][1]);
			break;
		case 6 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][2]);
			y1 = (float)((int)g0->y[1][3]);
			y2 = (float)((int)g0->y[2][3]);
			y3 = (float)((int)g0->y[2][2]);
			break;
		case 7 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[1][3]);
			y1 = (float)((int)g1->y[1][0]);
			y2 = (float)((int)g1->y[2][0]);
			y3 = (float)((int)g0->y[2][3]);
			break;
		case 8 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][0]);
			y1 = (float)((int)g0->y[2][1]);
			y2 = (float)((int)g0->y[3][1]);
			y3 = (float)((int)g0->y[3][0]);
			break;
		case 9 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][1]);
			y1 = (float)((int)g0->y[2][2]);
			y2 = (float)((int)g0->y[3][2]);
			y3 = (float)((int)g0->y[3][1]);
			break;
		case 10 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][2]);
			y1 = (float)((int)g0->y[2][3]);
			y2 = (float)((int)g0->y[3][3]);
			y3 = (float)((int)g0->y[3][2]);
			break;
		case 11 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[2][3]);
			y1 = (float)((int)g1->y[2][0]);
			y2 = (float)((int)g1->y[3][0]);
			y3 = (float)((int)g0->y[3][3]);
			break;
		case 12 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][0]);
			y1 = (float)((int)g0->y[3][1]);
			y2 = (float)((int)g3->y[0][1]);
			y3 = (float)((int)g3->y[0][0]);
			break;
		case 13 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][1]);
			y1 = (float)((int)g0->y[3][2]);
			y2 = (float)((int)g3->y[0][2]);
			y3 = (float)((int)g3->y[0][1]);
			break;
		case 14 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][2]);
			y1 = (float)((int)g0->y[3][3]);
			y2 = (float)((int)g3->y[0][3]);
			y3 = (float)((int)g3->y[0][2]);
			break;
		case 15 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			g2 = &groundArray[((z1 + 1) & maskZ) * 256 + ((x1 + 1) & maskX)];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][3]);
			y1 = (float)((int)g1->y[3][0]);
			y2 = (float)((int)g2->y[0][0]);
			y3 = (float)((int)g3->y[0][3]);
			break;
		default :
			GTFO("CGround::groundHeight - Bad index");
	}			

	if ((xp & 1) == (zp & 1)) {
		if (xf > zf) {
			h = fGroundY * (y0 + (y1 - y0) * xf + (y2 - y1) * zf);
		} else {
			h = fGroundY * (y0 + (y2 - y3) * xf + (y3 - y0) * zf);
		}
	} else {
		if ((1.0F - xf) > zf) {
			h = fGroundY * (y1 + (y0 - y1) * (1.0F - xf) + (y3 - y0) * zf);
		} else {
			h = fGroundY * (y1 + (y3 - y2) * (1.0F - xf) + (y2 - y1) * zf);
		}

	}

	// Check if we are on frozen water

	if (gWeather->getWeather() == WEATHER_SNOW) {
		if (h < fWaterHeight) {
			h = fWaterHeight;
		}
	}

	// Return it

	return(h);

}


/*

	CGround::fgroundNormal - Return surface normal over ground point

*/

//#ifdef WINCE
//extern "C" void __asm(const char *,...);
//
//static float	kmark1 = 1.0;
//
//static void	normalizeV(float *v) {
//
//	__asm(
//		"fmov.s @r4,fr0\n"
//		"fmov.s @r5,fr1\n"
//		"fmov.s @r6,fr2\n"
//		"fmul	fr0,fr0\n"
//		"fmul	fr1,fr1\n"
//		"fmul	fr2,fr2\n"
//		"fadd	fr1,fr0\n"
//		"fadd	fr2,fr0\n"
//		"fsqrt	fr0\n"
//		"fmov.s	@r7,fr1\n"
//		"fdiv	fr0,fr1\n"
//		"fmov.s @r4,fr0\n"
//		"fmov.s @r5,fr2\n"
//		"fmov.s @r6,fr3\n"
//		"fmul	fr1,fr0\n"
//		"fmul	fr1,fr2\n"
//		"fmul	fr1,fr3\n"
//		"fmov.s	fr0,@r4\n"
//		"fmov.s	fr2,@r5\n"
//		"fmov.s fr3,@r6\n",
//		&v->x,
//		&v->y,
//		&v->z,
//		&kmark1
//	);
//}
//
//#endif

CVector	CGround::fgroundNormal(const CVector &p) {

//	PROFILE_BLOCK(fgroundNormal);

	int	x1,z1;
	float	y0,y1,y2,y3;
	float	xf,zf;
	int	xp,zp;
	CVector	n;

	// Check if we are on frozen water

	if (gWeather->getWeather() == WEATHER_SNOW) {
		float	h;
		fGroundNormalHeight(p,n,h);
		if (h < fWaterHeight) {
			h = fWaterHeight;
			n.x = 0.0F;
			n.y = 1.0F;
			n.z = 0.0F;
			return(n);
		}
	}

	// Compute location and fractional location

	xp = ((int)p.x) / 8;
	zp = ((int)p.z) / 8;
	xf = p.x * 0.125F - xp;
	zf = p.z * 0.125F - zp;
	x1 = (xp / 4) & 0xff;
	z1 = (zp / 4) & 0xff;

	// Get quadrant tile pointers

	groundStruct	*g0,*g1,*g2,*g3;

	// Get heights for location

	int	tile = (xp & 3) + 4 * (zp & 3);

	switch(tile) {
		case 0 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][0]);
			y1 = (float)((int)g0->y[0][1]);
			y2 = (float)((int)g0->y[1][1]);
			y3 = (float)((int)g0->y[1][0]);
			break;
		case 1 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][1]);
			y1 = (float)((int)g0->y[0][2]);
			y2 = (float)((int)g0->y[1][2]);
			y3 = (float)((int)g0->y[1][1]);
			break;
		case 2 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][2]);
			y1 = (float)((int)g0->y[0][3]);
			y2 = (float)((int)g0->y[1][3]);
			y3 = (float)((int)g0->y[1][2]);
			break;
		case 3 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[0][3]);
			y1 = (float)((int)g1->y[0][0]);
			y2 = (float)((int)g1->y[1][0]);
			y3 = (float)((int)g0->y[1][3]);
			break;
		case 4 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][0]);
			y1 = (float)((int)g0->y[1][1]);
			y2 = (float)((int)g0->y[2][1]);
			y3 = (float)((int)g0->y[2][0]);
			break;
		case 5 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][1]);
			y1 = (float)((int)g0->y[1][2]);
			y2 = (float)((int)g0->y[2][2]);
			y3 = (float)((int)g0->y[2][1]);
			break;
		case 6 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][2]);
			y1 = (float)((int)g0->y[1][3]);
			y2 = (float)((int)g0->y[2][3]);
			y3 = (float)((int)g0->y[2][2]);
			break;
		case 7 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[1][3]);
			y1 = (float)((int)g1->y[1][0]);
			y2 = (float)((int)g1->y[2][0]);
			y3 = (float)((int)g0->y[2][3]);
			break;
		case 8 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][0]);
			y1 = (float)((int)g0->y[2][1]);
			y2 = (float)((int)g0->y[3][1]);
			y3 = (float)((int)g0->y[3][0]);
			break;
		case 9 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][1]);
			y1 = (float)((int)g0->y[2][2]);
			y2 = (float)((int)g0->y[3][2]);
			y3 = (float)((int)g0->y[3][1]);
			break;
		case 10 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][2]);
			y1 = (float)((int)g0->y[2][3]);
			y2 = (float)((int)g0->y[3][3]);
			y3 = (float)((int)g0->y[3][2]);
			break;
		case 11 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[2][3]);
			y1 = (float)((int)g1->y[2][0]);
			y2 = (float)((int)g1->y[3][0]);
			y3 = (float)((int)g0->y[3][3]);
			break;
		case 12 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][0]);
			y1 = (float)((int)g0->y[3][1]);
			y2 = (float)((int)g3->y[0][1]);
			y3 = (float)((int)g3->y[0][0]);
			break;
		case 13 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][1]);
			y1 = (float)((int)g0->y[3][2]);
			y2 = (float)((int)g3->y[0][2]);
			y3 = (float)((int)g3->y[0][1]);
			break;
		case 14 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][2]);
			y1 = (float)((int)g0->y[3][3]);
			y2 = (float)((int)g3->y[0][3]);
			y3 = (float)((int)g3->y[0][2]);
			break;
		case 15 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			g2 = &groundArray[((z1 + 1) & maskZ) * 256 + ((x1 + 1) & maskX)];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][3]);
			y1 = (float)((int)g1->y[3][0]);
			y2 = (float)((int)g2->y[0][0]);
			y3 = (float)((int)g3->y[0][3]);
			break;
		default :
			GTFO("CGround::groundHeight - Bad index");
	}			

	if ((xp & 1) == (zp & 1)) {

		if (xf > zf) {

			n.x = y0 - y1;
			n.y = 256.0F;
			n.z = y1 - y2;

		} else {

			n.x = y3 - y2;
			n.y = 256.0F;
			n.z = y0 - y3;

		}

	} else {

		if ((1.0 - xf) > zf) {

			n.x = y0 - y1;
			n.y = 256.0F;
			n.z = y0 - y3;

		} else {

			n.x = y3 - y2;
			n.y = 256.0F;
			n.z = y1 - y2;

		}

	}

	// Normalize the surface normal

	n.normalize();

	// Return it

	return(n);

}


void	CGround::fGroundNormal2(float *p,float *n) {
	int	x1,z1;
	float	y0,y1,y2,y3;
	float	xf,zf;
	int	xp,zp;
	float	nx,ny,nz;

	// Compute location and fractional location

	xp = ((int)p[0]) / 8;
	zp = ((int)p[2]) / 8;
	xf = p[0] * 0.125F - xp;
	zf = p[2] * 0.125F - zp;
	x1 = (xp / 4) & 0xff;
	z1 = (zp / 4) & 0xff;

	// Get quadrant tile pointers

	groundStruct	*g0,*g1,*g2,*g3;

	// Get heights for location

	int	tile = (xp & 3) + 4 * (zp & 3);

	switch(tile) {
		case 0 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][0]);
			y1 = (float)((int)g0->y[0][1]);
			y2 = (float)((int)g0->y[1][1]);
			y3 = (float)((int)g0->y[1][0]);
			break;
		case 1 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][1]);
			y1 = (float)((int)g0->y[0][2]);
			y2 = (float)((int)g0->y[1][2]);
			y3 = (float)((int)g0->y[1][1]);
			break;
		case 2 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][2]);
			y1 = (float)((int)g0->y[0][3]);
			y2 = (float)((int)g0->y[1][3]);
			y3 = (float)((int)g0->y[1][2]);
			break;
		case 3 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[0][3]);
			y1 = (float)((int)g1->y[0][0]);
			y2 = (float)((int)g1->y[1][0]);
			y3 = (float)((int)g0->y[1][3]);
			break;
		case 4 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][0]);
			y1 = (float)((int)g0->y[1][1]);
			y2 = (float)((int)g0->y[2][1]);
			y3 = (float)((int)g0->y[2][0]);
			break;
		case 5 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][1]);
			y1 = (float)((int)g0->y[1][2]);
			y2 = (float)((int)g0->y[2][2]);
			y3 = (float)((int)g0->y[2][1]);
			break;
		case 6 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][2]);
			y1 = (float)((int)g0->y[1][3]);
			y2 = (float)((int)g0->y[2][3]);
			y3 = (float)((int)g0->y[2][2]);
			break;
		case 7 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[1][3]);
			y1 = (float)((int)g1->y[1][0]);
			y2 = (float)((int)g1->y[2][0]);
			y3 = (float)((int)g0->y[2][3]);
			break;
		case 8 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][0]);
			y1 = (float)((int)g0->y[2][1]);
			y2 = (float)((int)g0->y[3][1]);
			y3 = (float)((int)g0->y[3][0]);
			break;
		case 9 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][1]);
			y1 = (float)((int)g0->y[2][2]);
			y2 = (float)((int)g0->y[3][2]);
			y3 = (float)((int)g0->y[3][1]);
			break;
		case 10 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][2]);
			y1 = (float)((int)g0->y[2][3]);
			y2 = (float)((int)g0->y[3][3]);
			y3 = (float)((int)g0->y[3][2]);
			break;
		case 11 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[2][3]);
			y1 = (float)((int)g1->y[2][0]);
			y2 = (float)((int)g1->y[3][0]);
			y3 = (float)((int)g0->y[3][3]);
			break;
		case 12 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][0]);
			y1 = (float)((int)g0->y[3][1]);
			y2 = (float)((int)g3->y[0][1]);
			y3 = (float)((int)g3->y[0][0]);
			break;
		case 13 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][1]);
			y1 = (float)((int)g0->y[3][2]);
			y2 = (float)((int)g3->y[0][2]);
			y3 = (float)((int)g3->y[0][1]);
			break;
		case 14 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][2]);
			y1 = (float)((int)g0->y[3][3]);
			y2 = (float)((int)g3->y[0][3]);
			y3 = (float)((int)g3->y[0][2]);
			break;
		case 15 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			g2 = &groundArray[((z1 + 1) & maskZ) * 256 + ((x1 + 1) & maskX)];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][3]);
			y1 = (float)((int)g1->y[3][0]);
			y2 = (float)((int)g2->y[0][0]);
			y3 = (float)((int)g3->y[0][3]);
			break;
		default :
			GTFO("CGround::groundHeight - Bad index");
	}			

	if ((xp & 1) == (zp & 1)) {

		if (xf > zf) {

			nx = y0 - y1;
			ny = 256.0F;
			nz = y1 - y2;

		} else {

			nx = y3 - y2;
			ny = 256.0F;
			nz = y0 - y3;

		}

	} else {

		if ((1.0 - xf) > zf) {

			nx = y0 - y1;
			ny = 256.0F;
			nz = y0 - y3;

		} else {

			nx = y3 - y2;
			ny = 256.0F;
			nz = y1 - y2;

		}

	}

	// Normalize the surface normal

	float	l = 1.0F / sqrt(nx * nx + ny * ny + nz * nz);

	// Shove in result

	n[0] = nx * l;
	n[1] = ny * l;
	n[2] = nz * l;

}


/*

	CGround::fGroundNormalHeight - Return normal AND height

*/

void	CGround::fGroundNormalHeight(const CVector &p,CVector &n,float &h) {
	int	x1,z1;
	float	y0,y1,y2,y3;
	float	xf,zf;
	int	xp,zp;

//	PROFILE_BLOCK(fgroundNormalHeight);

	// Compute location and fractional location

	xp = ((int)p.x) / 8;
	zp = ((int)p.z) / 8;
	xf = p.x * 0.125F - xp;
	zf = p.z * 0.125F - zp;
	x1 = (xp / 4) & 0xff;
	z1 = (zp / 4) & 0xff;

	// Get quadrant tile pointers

	groundStruct	*g0,*g1,*g2,*g3;

	// Get heights for location

	int	tile = (xp & 3) + 4 * (zp & 3);

	switch(tile) {
		case 0 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][0]);
			y1 = (float)((int)g0->y[0][1]);
			y2 = (float)((int)g0->y[1][1]);
			y3 = (float)((int)g0->y[1][0]);
			break;
		case 1 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][1]);
			y1 = (float)((int)g0->y[0][2]);
			y2 = (float)((int)g0->y[1][2]);
			y3 = (float)((int)g0->y[1][1]);
			break;
		case 2 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[0][2]);
			y1 = (float)((int)g0->y[0][3]);
			y2 = (float)((int)g0->y[1][3]);
			y3 = (float)((int)g0->y[1][2]);
			break;
		case 3 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[0][3]);
			y1 = (float)((int)g1->y[0][0]);
			y2 = (float)((int)g1->y[1][0]);
			y3 = (float)((int)g0->y[1][3]);
			break;
		case 4 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][0]);
			y1 = (float)((int)g0->y[1][1]);
			y2 = (float)((int)g0->y[2][1]);
			y3 = (float)((int)g0->y[2][0]);
			break;
		case 5 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][1]);
			y1 = (float)((int)g0->y[1][2]);
			y2 = (float)((int)g0->y[2][2]);
			y3 = (float)((int)g0->y[2][1]);
			break;
		case 6 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[1][2]);
			y1 = (float)((int)g0->y[1][3]);
			y2 = (float)((int)g0->y[2][3]);
			y3 = (float)((int)g0->y[2][2]);
			break;
		case 7 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[1][3]);
			y1 = (float)((int)g1->y[1][0]);
			y2 = (float)((int)g1->y[2][0]);
			y3 = (float)((int)g0->y[2][3]);
			break;
		case 8 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][0]);
			y1 = (float)((int)g0->y[2][1]);
			y2 = (float)((int)g0->y[3][1]);
			y3 = (float)((int)g0->y[3][0]);
			break;
		case 9 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][1]);
			y1 = (float)((int)g0->y[2][2]);
			y2 = (float)((int)g0->y[3][2]);
			y3 = (float)((int)g0->y[3][1]);
			break;
		case 10 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = (float)((int)g0->y[2][2]);
			y1 = (float)((int)g0->y[2][3]);
			y2 = (float)((int)g0->y[3][3]);
			y3 = (float)((int)g0->y[3][2]);
			break;
		case 11 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = (float)((int)g0->y[2][3]);
			y1 = (float)((int)g1->y[2][0]);
			y2 = (float)((int)g1->y[3][0]);
			y3 = (float)((int)g0->y[3][3]);
			break;
		case 12 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][0]);
			y1 = (float)((int)g0->y[3][1]);
			y2 = (float)((int)g3->y[0][1]);
			y3 = (float)((int)g3->y[0][0]);
			break;
		case 13 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][1]);
			y1 = (float)((int)g0->y[3][2]);
			y2 = (float)((int)g3->y[0][2]);
			y3 = (float)((int)g3->y[0][1]);
			break;
		case 14 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][2]);
			y1 = (float)((int)g0->y[3][3]);
			y2 = (float)((int)g3->y[0][3]);
			y3 = (float)((int)g3->y[0][2]);
			break;
		case 15 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			g2 = &groundArray[((z1 + 1) & maskZ) * 256 + ((x1 + 1) & maskX)];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = (float)((int)g0->y[3][3]);
			y1 = (float)((int)g1->y[3][0]);
			y2 = (float)((int)g2->y[0][0]);
			y3 = (float)((int)g3->y[0][3]);
			break;
		default :
			GTFO("CGround::groundHeight - Bad index");
	}			

	if ((xp & 1) == (zp & 1)) {

		if (xf > zf) {

			n.x = y0 - y1;
			n.y = 256.0F;
			n.z = y1 - y2;

			h = fGroundY * (y0 - n.x * xf - n.z * zf);

		} else {

			n.x = y3 - y2;
			n.y = 256.0F;
			n.z = y0 - y3;

			h = fGroundY * (y0 - n.x * xf - n.z * zf);

		}

	} else {

		if ((1.0F - xf) > zf) {

			n.x = y0 - y1;
			n.y = 256.0F;
			n.z = y0 - y3;

			h = fGroundY * (y1 + n.x * (1.0F - xf) - n.z * zf);

		} else {

			n.x = y3 - y2;
			n.y = 256.0F;
			n.z = y1 - y2;

			h = fGroundY * (y1 + n.x * (1.0F - xf) - n.z * zf);

		}

	}

	// Check if we are on frozen water

	if (gWeather->getWeather() == WEATHER_SNOW) {
		if (h < fWaterHeight) {
			h = fWaterHeight;
			n.x = 0.0F;
			n.y = 1.0F;
			n.z = 0.0F;
			return;
		}
	}

	// Normalize the surface normal

	n.normalize();

}


/*

	CGround::groundHeight - Return height over ground system

*/

int	CGround::groundHeight(unsigned int z,unsigned int x) {
	int	x1,z1;
	int	y0,y1,y2,y3;
	int	xf,zf;
	int	xp,zp;
	int	nx,ny,nz;
	int	h;

//	xf = IMULIDIV(x & (groundXZ * 256 / 4 - 1),65536,groundXZ * 256 / 4);
//	zf = IMULIDIV(z & (groundXZ * 256 / 4 - 1),65536,groundXZ * 256 / 4);

//	xp = x / (groundXZ * 256 / 4);
//	zp = z / (groundXZ * 256 / 4);
//
//	x1 = (xp / 4) & maskX;
//	z1 = (zp / 4) & maskZ;

	xf = (x & (32 * 256 / 4 - 1)) << 5;
	zf = (z & (32 * 256 / 4 - 1)) << 5;

	xp = x >> 11;
	zp = z >> 11;

	x1 = (xp >> 2) & maskX;
	z1 = (zp >> 2) & maskZ;

	// Get quadrant tile pointers

	groundStruct	*g0,*g1,*g2,*g3;

	// Get heights for location

	int	tile = (xp & 3) + 4 * (zp & 3);

	switch(tile) {
		case 0 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[0][0];
			y1 = g0->y[0][1];
			y2 = g0->y[1][1];
			y3 = g0->y[1][0];
			break;
		case 1 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[0][1];
			y1 = g0->y[0][2];
			y2 = g0->y[1][2];
			y3 = g0->y[1][1];
			break;
		case 2 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[0][2];
			y1 = g0->y[0][3];
			y2 = g0->y[1][3];
			y3 = g0->y[1][2];
			break;
		case 3 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = g0->y[0][3];
			y1 = g1->y[0][0];
			y2 = g1->y[1][0];
			y3 = g0->y[1][3];
			break;
		case 4 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[1][0];
			y1 = g0->y[1][1];
			y2 = g0->y[2][1];
			y3 = g0->y[2][0];
			break;
		case 5 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[1][1];
			y1 = g0->y[1][2];
			y2 = g0->y[2][2];
			y3 = g0->y[2][1];
			break;
		case 6 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[1][2];
			y1 = g0->y[1][3];
			y2 = g0->y[2][3];
			y3 = g0->y[2][2];
			break;
		case 7 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = g0->y[1][3];
			y1 = g1->y[1][0];
			y2 = g1->y[2][0];
			y3 = g0->y[2][3];
			break;
		case 8 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[2][0];
			y1 = g0->y[2][1];
			y2 = g0->y[3][1];
			y3 = g0->y[3][0];
			break;
		case 9 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[2][1];
			y1 = g0->y[2][2];
			y2 = g0->y[3][2];
			y3 = g0->y[3][1];
			break;
		case 10 :
			g0 = &groundArray[z1 * 256 + x1];
			y0 = g0->y[2][2];
			y1 = g0->y[2][3];
			y2 = g0->y[3][3];
			y3 = g0->y[3][2];
			break;
		case 11 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			y0 = g0->y[2][3];
			y1 = g1->y[2][0];
			y2 = g1->y[3][0];
			y3 = g0->y[3][3];
			break;
		case 12 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = g0->y[3][0];
			y1 = g0->y[3][1];
			y2 = g3->y[0][1];
			y3 = g3->y[0][0];
			break;
		case 13 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = g0->y[3][1];
			y1 = g0->y[3][2];
			y2 = g3->y[0][2];
			y3 = g3->y[0][1];
			break;
		case 14 :
			g0 = &groundArray[z1 * 256 + x1];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = g0->y[3][2];
			y1 = g0->y[3][3];
			y2 = g3->y[0][3];
			y3 = g3->y[0][2];
			break;
		case 15 :
			g0 = &groundArray[z1 * 256 + x1];
			g1 = &groundArray[z1 * 256 + ((x1 + 1) & maskX)];
			g2 = &groundArray[((z1 + 1) & maskZ) * 256 + ((x1 + 1) & maskX)];
			g3 = &groundArray[((z1 + 1) & maskZ) * 256 + x1];
			y0 = g0->y[3][3];
			y1 = g1->y[3][0];
			y2 = g2->y[0][0];
			y3 = g3->y[0][3];
			break;
		default :
			GTFO("CGround::groundHeight - Bad index");
	}			

	if ((xp & 1) == (zp & 1)) {
		if (xf > zf) {

			nx = y1 - y0;
			nz = y2 - y1;

			h = groundY * (y0 + ((nx * xf) >> 16) + ((nz * zf) >> 16));

		} else {

			nx = y2 - y3;
			nz = y3 - y0;

			h = groundY * (y0 + ((nx * xf) >> 16) + ((nz * zf) >> 16));

		}

	} else {

		if ((0x10000 - xf) > zf) {

			nx = y0 - y1;
			nz = y3 - y0;

			h = groundY * (y1 + ((nx * (0x10000 - xf)) >> 16) + ((nz * zf) >> 16));

		} else {

			nx = y3 - y2;
			nz = y2 - y1;

			h = groundY * (y1 + ((nx * (0x10000 - xf)) >> 16) + ((nz * zf) >> 16));

		}

	}

	// Check if we are on frozen water

	if (gWeather->getWeather() == WEATHER_SNOW) {
		if (h < waterHeight) h = waterHeight;
	}

	return(h);

}

///*
//
//	CGround::groundNormal - Return surface normal over ground system
//
//*/
//
//point	CGround::groundNormal(unsigned int z,unsigned int x) {
//	int	x1,z1;
//	int	y0,y1,y2,y3;
//	int	xf,zf;
//	int	xp,zp;
//	int	nx,ny,nz;
//	point	n;
//
//	// Check if we are on frozen water
//
//	if (gWeather->getWeather() == WEATHER_SNOW) {
//		if (groundHeight(z,x) < waterHeight) {
//			n.x = 0;
//			n.y = 0xffff;
//			n.z = 0;
//			return(n);
//		}
//	}
//
//	xf = IMULIDIV(x & (groundXZ * 256 / 4 - 1),65536,groundXZ * 256 / 4);
//	zf = IMULIDIV(z & (groundXZ * 256 / 4 - 1),65536,groundXZ * 256 / 4);
//
//	xp = x / (groundXZ * 256 / 4);
//	zp = z / (groundXZ * 256 / 4);
//
//	x1 = (xp / 4) & maskX;
//	z1 = (zp / 4) & maskZ;
//
//	// Get quadrant tile pointers
//
//	groundStruct	*g0,*g1,*g2,*g3;
//
//	g0 = &groundArray[z1 * maxGroundX + x1];
//	g1 = &groundArray[z1 * maxGroundX + ((x1 + 1) & maskX)];
//	g2 = &groundArray[((z1 + 1) & maskZ) * maxGroundX + ((x1 + 1) & maskX)];
//	g3 = &groundArray[((z1 + 1) & maskZ) * maxGroundX + x1];
//
//	// Get heights for location
//
//	int	tile = (xp & 3) + 4 * (zp & 3);
//
//	switch(tile) {
//		case 0 :
//			y0 = g0->y[0][0] * groundY;
//			y1 = g0->y[0][1] * groundY;
//			y2 = g0->y[1][1] * groundY;
//			y3 = g0->y[1][0] * groundY;
//			break;
//		case 1 :
//			y0 = g0->y[0][1] * groundY;
//			y1 = g0->y[0][2] * groundY;
//			y2 = g0->y[1][2] * groundY;
//			y3 = g0->y[1][1] * groundY;
//			break;
//		case 2 :
//			y0 = g0->y[0][2] * groundY;
//			y1 = g0->y[0][3] * groundY;
//			y2 = g0->y[1][3] * groundY;
//			y3 = g0->y[1][2] * groundY;
//			break;
//		case 3 :
//			y0 = g0->y[0][3] * groundY;
//			y1 = g1->y[0][0] * groundY;
//			y2 = g1->y[1][0] * groundY;
//			y3 = g0->y[1][3] * groundY;
//			break;
//		case 4 :
//			y0 = g0->y[1][0] * groundY;
//			y1 = g0->y[1][1] * groundY;
//			y2 = g0->y[2][1] * groundY;
//			y3 = g0->y[2][0] * groundY;
//			break;
//		case 5 :
//			y0 = g0->y[1][1] * groundY;
//			y1 = g0->y[1][2] * groundY;
//			y2 = g0->y[2][2] * groundY;
//			y3 = g0->y[2][1] * groundY;
//			break;
//		case 6 :
//			y0 = g0->y[1][2] * groundY;
//			y1 = g0->y[1][3] * groundY;
//			y2 = g0->y[2][3] * groundY;
//			y3 = g0->y[2][2] * groundY;
//			break;
//		case 7 :
//			y0 = g0->y[1][3] * groundY;
//			y1 = g1->y[1][0] * groundY;
//			y2 = g1->y[2][0] * groundY;
//			y3 = g0->y[2][3] * groundY;
//			break;
//		case 8 :
//			y0 = g0->y[2][0] * groundY;
//			y1 = g0->y[2][1] * groundY;
//			y2 = g0->y[3][1] * groundY;
//			y3 = g0->y[3][0] * groundY;
//			break;
//		case 9 :
//			y0 = g0->y[2][1] * groundY;
//			y1 = g0->y[2][2] * groundY;
//			y2 = g0->y[3][2] * groundY;
//			y3 = g0->y[3][1] * groundY;
//			break;
//		case 10 :
//			y0 = g0->y[2][2] * groundY;
//			y1 = g0->y[2][3] * groundY;
//			y2 = g0->y[3][3] * groundY;
//			y3 = g0->y[3][2] * groundY;
//			break;
//		case 11 :
//			y0 = g0->y[2][3] * groundY;
//			y1 = g1->y[2][0] * groundY;
//			y2 = g1->y[3][0] * groundY;
//			y3 = g0->y[3][3] * groundY;
//			break;
//		case 12 :
//			y0 = g0->y[3][0] * groundY;
//			y1 = g0->y[3][1] * groundY;
//			y2 = g3->y[0][1] * groundY;
//			y3 = g3->y[0][0] * groundY;
//			break;
//		case 13 :
//			y0 = g0->y[3][1] * groundY;
//			y1 = g0->y[3][2] * groundY;
//			y2 = g3->y[0][2] * groundY;
//			y3 = g3->y[0][1] * groundY;
//			break;
//		case 14 :
//			y0 = g0->y[3][2] * groundY;
//			y1 = g0->y[3][3] * groundY;
//			y2 = g3->y[0][3] * groundY;
//			y3 = g3->y[0][2] * groundY;
//			break;
//		case 15 :
//			y0 = g0->y[3][3] * groundY;
//			y1 = g1->y[3][0] * groundY;
//			y2 = g2->y[0][0] * groundY;
//			y3 = g3->y[0][3] * groundY;
//			break;
//		default :
//			GTFO("CGround::groundHeight - Bad index");
//	}			
//
//	if ((xp & 1) == (zp & 1)) {
//		if (xf > zf) {
//
//			n.x = y0 - y1;
//			n.y = groundXZ * 256 / 4;
//			n.z = y1 - y2;
//
//			n = normalizeVectorLong(&n);
//
//		} else {
//
//			n.x = y3 - y2;
//			n.y = groundXZ * 256 / 4;
//			n.z = y0 - y3;
//
//			n = normalizeVectorLong(&n);
//
//		}
//
//	} else {
//
//		if ((0x10000 - xf) > zf) {
//
//			n.x = y0 - y1;
//			n.y = groundXZ * 256 / 4;
//			n.z = y0 - y3;
//
//			n = normalizeVectorLong(&n);
//
//		} else {
//
//			n.x = y3 - y2;
//			n.y = groundXZ * 256 / 4;
//			n.z = y1 - y2;
//
//			n = normalizeVectorLong(&n);
//
//		}
//
//	}
//
//	return(n);
//
//}

/*

	groundWrapXZ - Return position wrapped to the ground X,Z extents

*/

CVector	CGround::groundWrapXZ(const CVector &p) {
	float maxX = float(maxGroundX * groundXZ);
	float maxZ = float(maxGroundZ * groundXZ);
	CVector pos = p;
	while (pos.x < 0.0F) pos.x += maxX;
	while (pos.z < 0.0F) pos.z += maxZ;
	while (pos.x >= maxX) pos.x -= maxX;
	while (pos.z >= maxZ) pos.z -= maxZ;
	return pos;
}

point	CGround::groundWrapXZ(const point &p) {
	point pos;
	pos.x = groundWrapX(p.x);
	pos.z = groundWrapZ(p.z);
	pos.y = p.y;
	return pos;
}

/*

	getType - Return type over ground point

*/

int	CGround::getType(const CVector &p) {
//	point	pnt;
//	p.cvtToPoint(&pnt);
//	return(getType(pnt));

	// Check if under water

//	if (fgroundHeight(p) <= fWaterHeight) {
	if (p.y <= fWaterHeight) {
		if (gWeather->getWeather() == WEATHER_SNOW) {
			return(GROUND_ICE);
		} else {
			return(GROUND_WATER2);
		}
	}

	// Get grid array coordinates

	int	xp = (int)(p.x / 32.0F);
	int	zp = (int)(p.z / 32.0F);

	// Return type

	return(groundArrayTextureType(zp,xp));

}


int	CGround::getType(const point &p) {

	GTFO("CGround::getType - Called with a point instead of CVector");

	// Check for water

	if (groundHeight(p.z,p.x) <= waterHeight) {
		if (gWeather->getWeather() == WEATHER_SNOW) {
			return(GROUND_ICE);
		} else {
			return(GROUND_WATER2);
		}
	}

	// Get the grid array coordinates

	int zp = computeGridZ(p.z);
	int xp = computeGridX(p.x);

	return(groundArrayTextureType(zp,xp));

}

/*

	getTypeActions - Determine what actions a given ground point can have

	Return format:	int with the following info:
				upper 16-bits contains ground type ((n & 0xFFFF0000) >> 16);
				lower 16-bits contains ground depth and action values
				upper 8-bits contain ground depth
				lower 8-bits contain action flags of following values:
					CAN_THROW_DIRT   = 1
					CAN_LEAVE_SKID   = 2
					CAN_LEAVE_TRACKS = 4
					CAN_CAUSE_SMOKE  = 8

*/

int	CGround::getTypeActions(const CVector &p) {
//	point	pnt;
//	p.cvtToPoint(&pnt);
//	return(getTypeActions(pnt));
	int	groundType;
	int	depth;
	int	result = 0;

	// Get ground type

	groundType = getType(p);

	// Compute ground depth

	depth = groundType - ((groundType / 100) * 100);

	// Subtract depth from ground type

	groundType -= depth;

	switch (groundType)
	{
		case GROUND_CEMENT:
			result = (CAN_LEAVE_SKID | CAN_CAUSE_SMOKE);
			break;

		case GROUND_DIRT:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS | CAN_CAUSE_SMOKE);
			break;

		case GROUND_WATER:
			result = CAN_THROW_DIRT;
			break;

		case GROUND_MUD:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_SAND:
			result = (CAN_THROW_DIRT | CAN_CAUSE_SMOKE);
			break;

		case GROUND_GRASS:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_GRAVEL:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_ICE:
			result = 0;
			break;

		case GROUND_SNOW:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_METAL:
			result = 0;	
			break;

		case GROUND_WOOD:
			result = 0;
			break;

		case GROUND_ROCK:
			result = 0;
			break;

		default:
			result = 0;
	}

	// Check if we are on snow

	if (gWeather->getWeather() == WEATHER_SNOW) {
		// Always leave tire tracks on snow
		result |= CAN_LEAVE_TRACKS;
	}

	//!KLUDGE! Divide depth by 2 because we aren't using Monster Truck
	//	   size tires anymore

	depth /= 2;

	// Format and return result

	result = result | (depth << 8) | (groundType << 16);

	return(result);

}

int	CGround::getTypeActions(const point &p) {
	int	groundType;
	int	depth;
	int	result = 0;

	GTFO("CGround::getTypeActions - Called with a point");

	// Get ground type

	groundType = getType(p);

	// Compute ground depth

	depth = groundType - ((groundType / 100) * 100);

	// Subtract depth from ground type

	groundType -= depth;

	switch (groundType)
	{
		case GROUND_CEMENT:
			result = (CAN_LEAVE_SKID | CAN_CAUSE_SMOKE);
			break;

		case GROUND_DIRT:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS | CAN_CAUSE_SMOKE);
			break;

		case GROUND_WATER:
			result = CAN_THROW_DIRT;
			break;

		case GROUND_MUD:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_SAND:
			result = (CAN_THROW_DIRT | CAN_CAUSE_SMOKE);
			break;

		case GROUND_GRASS:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_GRAVEL:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_ICE:
			result = 0;
			break;

		case GROUND_SNOW:
			result = (CAN_THROW_DIRT | CAN_LEAVE_TRACKS);
			break;

		case GROUND_METAL:
			result = 0;	
			break;

		case GROUND_WOOD:
			result = 0;
			break;

		case GROUND_ROCK:
			result = 0;
			break;

		default:
			result = 0;
	}

	// Check if we are on snow

	if (gWeather->getWeather() == WEATHER_SNOW) {
		// Always leave tire tracks on snow
		result |= CAN_LEAVE_TRACKS;
	}

	//!KLUDGE! Divide depth by 2 because we aren't using Monster Truck
	//	   size tires anymore

	depth /= 2;

	// Format and return result

	result = result | (depth << 8) | (groundType << 16);

	return(result);

}

/////////////////////////////////////////////////////////////////////////////
//
// Water code
//
/////////////////////////////////////////////////////////////////////////////

void	resetWater() {
	waterHeight = 84 * 256;
	origWaterHeight = waterHeight;
	waterTideHeight = 0.5;
	waterTidePeriod = 8;
	waterLevelTime = 0;
	waterFrame = 0;
	waterFrameTime = 0;
	waterTimePerFrame = 0x1000 / 2;
	waterOpacity = 0xe000;
	waterR = 0xff * 256;
	waterG = 0xff * 256;
	waterB = 0xff * 256;
}

int	getWaterLevel() {
	if (gameLoopFlag && gEditor->off()) {
		return(waterHeight);
	} else {
		return(origWaterHeight);
	}
}

void	setWaterLevel(int l, int setOriginalLevel /* = 1 */) {
	if (setOriginalLevel) origWaterHeight = l;
	waterHeight = l;
}

float	getWaterTideHeight() {
	return(waterTideHeight);
}

void	setWaterTideHeight(float h) {
	waterTideHeight = h;
}

int	getWaterTidePeriod() {
	return(waterTidePeriod);
}

void	setWaterTidePeriod(int p) {
	if (p < 1) p = 1;
	waterTidePeriod = p;
}

int	getWaterOpacity() {
	return(waterOpacity / 256);
}

void	setWaterOpacity(int o) {
	waterOpacity = (o * 256) & 0xffff;
}

int	getWaterR() {
	return(waterR / 256);
}

void	setWaterR(int r) {
	waterR = (r * 256) & 0xffff;
}

int	getWaterG() {
	return(waterG / 256);
}

void	setWaterG(int g) {
	waterG = (g * 256) & 0xffff;
}

int	getWaterB() {
	return(waterB / 256);
}

void	setWaterB(int b) {
	waterB = (b * 256) & 0xffff;
}

float	getWaterHeightF() {
	return(fWaterHeight);
}

/////////////////////////////////////////////////////////////////////////////
//
// Water rendering code
//
/////////////////////////////////////////////////////////////////////////////

/*

	renderUnderWater - Render forward water plane

*/

static unsigned short	wp2[6] = { 0,1,2,0,2,3 };

static void	renderUnderWater() {
	SD3DTLVertex	*vList = (SD3DTLVertex*)g3D->getTempVertexBuffer();

	const unsigned int	waterColor2 = (waterColor & 0xffffff) | 0x3f000000;

	vList[0].x = 0.0F;
	vList[0].y = 0.0F;
	vList[0].z = 1.0F;
	vList[0].w = 1.0F;
	vList[0].bgra = waterColor2;
	vList[0].spec = 0;
	vList[0].u = 0.0F;
	vList[0].v = 0.0F;

	vList[1].x = (float)PIXX;
	vList[1].y = 0.0F;
	vList[1].z = 1.0F;
	vList[1].w = 1.0F;
	vList[1].bgra = waterColor2;
	vList[1].spec = 0;
	vList[1].u = 1.0F;
	vList[1].v = 0.0F;

	vList[2].x = (float)PIXX;
	vList[2].y = (float)PIXY;
	vList[2].z = 1.0F;
	vList[2].w = 1.0F;
	vList[2].bgra = waterColor2;
	vList[2].spec = 0;
	vList[2].u = 1.0F;
	vList[2].v = 1.0F;

	vList[3].x = 0.0F;
	vList[3].y = (float)PIXY;
	vList[3].z = 1.0F;
	vList[3].w = 1.0F;
	vList[3].bgra = waterColor2;
	vList[3].spec = 0;
	vList[3].u = 0.0F;
	vList[3].v = 1.0F;

	// Render face

	g3D->setPolyType(POLY_ZREAD);
	g3D->polyList(vList,4,wp2,2);
	g3D->setPolyType(POLY_ZBUFFER);

}

/*

	CGround::renderWater - Render the water

*/

#ifdef WINCE

static unsigned short	wpListOver[24] = {
	0,3,4,0,4,1,
	1,4,5,1,5,2,
	3,6,7,3,7,4,
	4,7,8,4,8,5
};	

static unsigned short	wpListUnder[24] = {
	0,4,3,0,1,4,
	1,5,4,1,2,5,
	3,7,6,3,4,7,
	4,8,7,4,5,8
};

#else

static unsigned short	wpListOver[32 * 3] = {

	// Strip 1, 16 triangles, 2 rows

	 0, 5, 6,
	 0, 6, 1,
	 1, 6, 2,
	 2, 6, 7,
	 7, 8, 2,
	 2, 8, 3,
	 3, 8, 4,
	 4, 8, 9,

	 9, 8,14,
	14, 8,13,
	13, 8,12,
	12, 8, 7,
	 7, 6,12,
	12, 6,11,
	11, 6,10,
	10, 6, 5,

	// Strip 2, 16 triangles, 2 rows

	10,15,16,
	10,16,11,
	11,16,12,
	12,16,17,
	17,18,12,
	12,18,13,
	13,18,14,
	14,18,19,

	19,18,24,
	24,18,23,
	23,18,22,
	22,18,17,
	17,16,22,
	22,16,21,
	21,16,20,
	20,16,15

};

static unsigned short	wpListUnder[32 * 3] = {
	 6, 5, 0,
	 1, 6, 0,
	 2, 6, 1,
	 7, 6, 2,
	 2, 8, 7,
	 3, 8, 2,
	 4, 8, 3,
	 9, 8, 4,
	14, 8, 9,
	13, 8,14,
	12, 8,13,
	 7, 8,12,
	12, 6, 7,
	11, 6,12,
	10, 6,11,
	 5, 6,10,
	16,15,10,
	11,16,10,
	12,16,11,
	17,16,12,
	12,18,17,
	13,18,12,
	14,18,13,
	19,18,14,
	24,18,19,
	23,18,24,
	22,18,23,
	17,18,22,
	22,16,17,
	21,16,22,
	20,16,21,
	15,16,20

};

#endif

void	CGround::renderWater() {
	int	xp,zp;

	// Make sure floating waterHeight gets updated

	fWaterHeight = (float)waterHeight / 256.0;

	// Make sure we have water level

	if (waterHeight == 0) return;

	// Get the tile that the view is over

	xp = computeGridX(vx);
	zp = computeGridZ(vz);

//	int w = gWeather->getWeather();
//	if ((w == WEATHER_NIGHT) || (w == WEATHER_DUSK)) {
//		waterOpacity = 0x4000;
//	} else if  (w == WEATHER_RAIN) {
//		waterOpacity = 0x8000;
//	} else if  (w == WEATHER_PITCH_BLACK) {
//		waterOpacity = 0x1000;
//	} else if  (w == WEATHER_SNOW) {
//		waterOpacity = 0xf000;
//	} else {
//		waterOpacity = 0xc000;
//	}

	g3D->texture(&waterTexture[waterFrame]);
	g3D->setOrigin(vzero);
	g3D->enableBlend();

	if (gWeather->getWeather() != WEATHER_SNOW) {
		waterFrameTime += deltaT;
		if (waterFrameTime > waterTimePerFrame) {
			waterFrameTime -= waterTimePerFrame;
			waterFrame++;
			if (waterFrame >= MAX_WATER_TEXTURE) {
				waterFrame = 0;
			}
		}
	}

	int	wr = (int)((float)waterR * gWeather->getLightScalar());
	int	wg = (int)((float)waterG * gWeather->getLightScalar());
	int	wb = (int)((float)waterB * gWeather->getLightScalar());

	if (gBlackAndWhiteFlag) {
		int	v;
		v = (int)((float)wr * 0.30F + (float)wg * 0.59F + (float)wb * 0.11F);
		wr = wg = wb = v;
	}

	waterColor = makeRGB32(wr / 256,wg / 256,wb / 256);
	waterColor = waterColor | (((waterOpacity >> 8) & 0xff) << 24);

	if (APImode == 0) {

		// Draw the water array

		int	x,z;
		int	x1,z1,x2,z2;

		x1 = -groundVisX;
		if (minDrawX > x1) x1 = minDrawX;

		x2 = groundVisX;
		if (maxDrawX < x2) x2 = maxDrawX;

		z1 = -groundVisZ;
		if (minDrawZ > z1) z1 = minDrawZ;

		z2 = groundVisZ;
		if (maxDrawZ < z2) z2 = maxDrawZ;

		for (z = z1; z <= z2; z++) {
			for (x = x1; x <= x2; x++) {
				codeWaterPoint(xp + x,zp + z,xp,zp);
			}
		}

		for (z = z1; z < 0; z++) {
			for (x = x1; x < 0; x++) {
				renderWaterTile(xp + x,zp + z,xp,zp);
			}
			for (x = x2 - 1; x >= 0; x--) {
				renderWaterTile(xp + x,zp + z,xp,zp);
			}
		}
		for (z = z2 - 1; z >= 0; z--) {
			for (x = x1; x < 0; x++) {
				renderWaterTile(xp + x,zp + z,xp,zp);
			}
			for (x = x2 - 1; x >= 0; x--) {
				renderWaterTile(xp + x,zp + z,xp,zp);
			}
		}

	} else {

#ifdef WINCE

		// Draw 4 polygons, clipped, because Dreamcast fogs per pixel

		CVector	pos;
		pos.x = (float)xp * 32.0F;
		pos.y = fWaterHeight;
		pos.z = (float)zp * 32.0F;
		g3D->setOrigin(pos);

		wList[0].x = -groundVisX * 32.0F;
		wList[0].y = 0.0F;
		wList[0].z = -groundVisZ * 32.0F;
		wList[0].reserved = 0;
		wList[0].bgra = waterColor;
//		wList[0].spec = 0xff000000;
		wList[0].spec = 0;
		wList[0].u = -groundVisX;
		wList[0].v = -groundVisZ;

		wList[1].x = 0.0F;
		wList[1].y = 0.0F;
		wList[1].z = -groundVisZ * 32.0F;
		wList[1].reserved = 0;
		wList[1].bgra = waterColor;
//		wList[1].spec = 0xff000000;
		wList[1].spec = 0;
		wList[1].u = 0.0F;
		wList[1].v = -groundVisZ;

		wList[2].x = groundVisX * 32.0F;
		wList[2].y = 0.0F;
		wList[2].z = -groundVisZ * 32.0F;
		wList[2].reserved = 0;
		wList[2].bgra = waterColor;
//		wList[2].spec = 0xff000000;
		wList[2].spec = 0;
		wList[2].u = groundVisX;
		wList[2].v = -groundVisZ;

		wList[3].x = -groundVisX * 32.0F;
		wList[3].y = 0.0F;
		wList[3].z = 0.0F;
		wList[3].reserved = 0;
		wList[3].bgra = waterColor;
//		wList[3].spec = 0xff000000;
		wList[3].spec = 0;
		wList[3].u = -groundVisX;
		wList[3].v = 0.0F;

		wList[4].x = 0.0F;
		wList[4].y = 0.0F;
		wList[4].z = 0.0F;
		wList[4].reserved = 0;
		wList[4].bgra = waterColor;
		wList[4].spec = 0;
		wList[4].u = 0.0F;
		wList[4].v = 0.0F;

		wList[5].x = groundVisX * 32.0F;
		wList[5].y = 0.0F;
		wList[5].z = 0.0F;
		wList[5].reserved = 0;
		wList[5].bgra = waterColor;
//		wList[5].spec = 0xff000000;
		wList[5].spec = 0;
		wList[5].u = groundVisX;
		wList[5].v = 0.0F;

		wList[6].x = -groundVisX * 32.0F;
		wList[6].y = 0.0F;
		wList[6].z = groundVisZ * 32.0F;
		wList[6].reserved = 0;
		wList[6].bgra = waterColor;
//		wList[6].spec = 0xff000000;
		wList[6].spec = 0;
		wList[6].u = -groundVisX;
		wList[6].v = groundVisZ;

		wList[7].x = 0.0F;
		wList[7].y = 0.0F;
		wList[7].z = groundVisZ * 32.0F;
		wList[7].reserved = 0;
		wList[7].bgra = waterColor;
//		wList[7].spec = 0xff000000;
		wList[7].spec = 0;
		wList[7].u = 0.0F;
		wList[7].v = groundVisZ;

		wList[8].x = groundVisX * 32.0F;
		wList[8].y = 0.0F;
		wList[8].z = groundVisZ * 32.0F;
		wList[8].reserved = 0;
		wList[8].bgra = waterColor;
//		wList[8].spec = 0xff000000;
		wList[8].spec = 0;
		wList[8].u = groundVisX;
		wList[8].v = groundVisZ;

		g3D->setTextureClamp(0,0);
		g3D->enableBlend();
		g3D->enableClipping();
		CVector	view;
		view = g3D->getViewPosition();
		if (view.y < fWaterHeight) {
			g3D->polyList(wList,9,wpListUnder,8);
		} else {
			g3D->polyList(wList,9,wpListOver,8);
		}
		g3D->disableClipping();
		g3D->disableBlend();
		g3D->setTextureClamp(1,1);

#else

		// Draw a 8x8 grid chopped up into 4 4x4 pieces, because
		// some cards don't interpolate fog very well

		CVector	pos;
		pos.x = (float)xp * 32.0F;
		pos.y = fWaterHeight;
		pos.z = (float)zp * 32.0F;

		int	i = 0,x,z;
		for (z = 0; z < 5; z++) {
			for (x = 0; x < 5; x++) {
				SD3DLVertex *w = &wList[i++];
				w->x = (float)x * groundVisX * 8.0F;
				w->y = 0.0F;
				w->z = (float)z * groundVisZ * 8.0F;
				w->reserved = 0;
				w->bgra = waterColor;
				w->spec = 0;
				w->u = w->x / 32.0F;
				w->v = w->z / 32.0F;
			}
		}

		g3D->setTextureClamp(0,0);
		g3D->enableBlend();
		g3D->enableClipping();
		CVector	view;
		view = g3D->getViewPosition();
		unsigned short *pointList;
		if (view.y < fWaterHeight) {
			pointList = wpListUnder;
		} else {
			pointList = wpListOver;
		}
		g3D->setOrigin(pos);
		g3D->polyList(wList,25,pointList,32);
		pos.x -= groundVisX * 32.0F;
		g3D->setOrigin(pos);
		g3D->polyList(wList,25,pointList,32);
		pos.z -= groundVisZ * 32.0F;
		g3D->setOrigin(pos);
		g3D->polyList(wList,25,pointList,32);
		pos.x += groundVisX * 32.0F;
		g3D->setOrigin(pos);
		g3D->polyList(wList,25,pointList,32);

		g3D->disableClipping();
		g3D->disableBlend();
		g3D->setTextureClamp(1,1);



#endif // WINCE

	}








//	//!TEST!
//
//	#ifdef LEVEL_EDITOR
//	if (keyset[KEY_3] && keyset[KEY_LCTRL]) {
//		waterHeight += 256;
//		keyset[KEY_3] = 0;
//		char	text[256];
//		sprintf(text,"Water height : %d",waterHeight / 256);
//		displayMessage(text,2 * 65536);
//	}
//	if (keyset[KEY_4] && keyset[KEY_LCTRL]) {
//		waterHeight -= 256;
//		keyset[KEY_F10] = 0;
//		char	text[256];
//		sprintf(text,"Water height : %d",waterHeight / 256);
//		displayMessage(text,2 * 65536);
//	}
//	#endif

	// Check if eye is under water

	if (vy < waterHeight) {
		g3D->enableBlend();
		renderUnderWater();
	}

	// Turn off blend

	g3D->disableBlend();

}

/*

	CGround::codeWaterPoint - Rotate this point for water array

*/

void	CGround::codeWaterPoint(int x,int z,int xp,int zp) {
	CVector	v;

	// Compute vertex location

	int	i = meshIndex(z - zp + groundVisZ,x - xp + groundVisX);

	// Code the point

	x = x & maskX;
	z = z & maskZ;
	v.x = (float)x * fGroundXZ;
	v.y = fWaterHeight;
	v.z = (float)z * fGroundXZ;

	worldCode[i] = g3D->returnCode(&v.x);

}


/*

	CGround::renderWaterTile - Render a water tile

*/

static unsigned short	wpl[12] = { 0,1,2,0,2,3,0,3,2,0,2,1 };

void	CGround::renderWaterTile(int x,int z,int xp,int zp) {
	int	xx,zz;
	orginStruct	o;
	int	y0,y1,y2,y3;
	facet4Struct	f;
	int	baseZ,baseX;
	int	i;

	// Perform rotational trivial rejection

	xx = x - xp;
	zz = z - zp;
	if (xx * xx + zz * zz > groundVisXZSquared) return;

	//!TEST! Don't draw outside of defined bounds for now

	if (x < 0) return;
	if (z < 0) return;
	if (x >= maxGroundX) return;
	if (z >= maxGroundZ) return;

	// Compute base coordinates

	baseZ = (z - zp + groundVisZ) & 0xff;
	baseX = (x - xp + groundVisX) & 0xff;

	// Get ground coordinates

	gv0 = meshIndex(baseZ,baseX);
	gv1 = meshIndex(baseZ,baseX + 1);
	gv2 = meshIndex(baseZ + 1,baseX + 1);
	gv3 = meshIndex(baseZ + 1,baseX);

	// Perform quick vis check

	if ((worldCode[gv0] & worldCode[gv1] & worldCode[gv2] & worldCode[gv3]) != 0) {
		return;
	}

	// Turn on HW clipper if necessary

	if (((worldCode[gv0] | worldCode[gv1] | worldCode[gv2] | worldCode[gv3]) & 0x10) != 0) {
		g3D->enableClipping();
	} else {
		g3D->disableClipping();
	}

	// Get heights

	y0 = groundY * groundArrayY0(z,x);
	y1 = groundY * groundArrayY0(z,x + 1);
	y2 = groundY * groundArrayY0(z + 1,x + 1);
	y3 = groundY * groundArrayY0(z + 1,x);

	// Check if we need to draw a tile here

	if ((y0 <= waterHeight) || (y1 <= waterHeight) || (y2 <= waterHeight) || (y3 <= waterHeight)) {
	} else {
		return;
	}

	// Make floating point versions of coordinates

	float	fx = (float)x * fGroundXZ;
	float	fz = (float)z * fGroundXZ;

	// Draw face

	wList[0].x = fx;
	wList[0].y = fWaterHeight;
	wList[0].z = fz;
	wList[0].reserved = 0;
	wList[0].bgra = waterColor;
	wList[0].spec = 0;
	wList[0].u = 0.0;
	wList[0].v = 0.0;

	wList[1].x = fx + fGroundXZ;
	wList[1].y = fWaterHeight;
	wList[1].z = fz;
	wList[1].reserved = 0;
	wList[1].bgra = waterColor;
	wList[1].spec = 0;
	wList[1].u = 1.0;
	wList[1].v = 0.0;

	wList[2].x = fx + fGroundXZ;
	wList[2].y = fWaterHeight;
	wList[2].z = fz + fGroundXZ;
	wList[2].reserved = 0;
	wList[2].bgra = waterColor;
	wList[2].spec = 0;
	wList[2].u = 1.0;
	wList[2].v = 1.0;

	wList[3].x = fx;
	wList[3].y = fWaterHeight;
	wList[3].z = fz + fGroundXZ;
	wList[3].reserved = 0;
	wList[3].bgra = waterColor;
	wList[3].spec = 0;
	wList[3].u = 0.0;
	wList[3].v = 1.0;

	g3D->polyList(wList,4,wpl,4);

}

/*

	CGround::processWater - Animate the water level a bit

*/

void	CGround::processWater() {

	// Animate water level

	if (gameLoopFlag) {
		if (gWeather->getWeather() != WEATHER_SNOW) {
			waterLevelTime = (waterLevelTime + deltaT / waterTidePeriod) & 0xffff;
			waterHeight = origWaterHeight + (fmul(sine(waterLevelTime),FLT2FXD16(waterTideHeight))) / 256 / 2;
		} else {
//			snowOpacity += deltaT / 200;
//			if (snowOpacity > 0x7fff) snowOpacity = 0x7fff;
		}
	}

//	waterHeight = origWaterHeight;

//	// Process snow
//
//	if (gWeather->getWeather() == WEATHER_SNOW) {
//
//		// Pick a random tile and add some snow to it
//
//		int	time;
//		int	i;
//		i = rand() * gTextureList->getCount() / RAND_MAX;
//		gTextureList->select(i);
//		for (time = 0; time < 20; time++) {
//			int	r;
//			r = rand() & 0xff;
//			r = r * 3;
//			int	j;
//			j = (rand() & 0x3f) + 0xc0;
//			texturePal[r + 0] = j;
//			texturePal[r + 1] = j;
//			texturePal[r + 2] = j;
//		}
//		gTextureList->modify(i);
//
//	}

}

/*

	CGround::isWaterVisible - Return true if we can potentially see any water 
	                          from the view position

*/

int	CGround::isWaterVisible() {
//	int	x,z,xp,zp;
//
//	// Make sure that reflections are on
//
//	if (gReflectionFlag == 0) return(0);
//
//	// Make sure that acceleration is turned on
//
//	if (APImode == 0) return(0);
//
////	// Make sure that it isn't snowing
////
////	if (gWeather->getWeather() == WEATHER_SNOW) return(0);
//
//	// Make sure that we aren't under water
//
//	if (vy < waterHeight) {
//		return(0);
//	}
//
//	// Get the tile that the view is over
//
//	point v = getViewPosition();
//
//	xp = computeGridX(v.x);
//	zp = computeGridZ(v.z);
//
//	// Figure out visible extents to rotate
//
//	point	p;
//
//	p.x = groundVisZ * groundXZ * 256;
//	p.y = groundVisZ * groundXZ * 256;
//	p.z = groundVisZ * groundXZ * 256;
//
//	point	r[5];
//
//	r[0].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
//	r[0].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
//	r[0].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);
//
//	p.x = -p.x;
//
//	r[1].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
//	r[1].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
//	r[1].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);
//
//	p.y = -p.y;
//
//	r[2].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
//	r[2].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
//	r[2].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);
//
//	p.x = -p.x;
//
//	r[3].x = fmul(p.x,im1) + fmul(p.y,im4) + fmul(p.z,im7);
//	r[3].y = fmul(p.x,im2) + fmul(p.y,im5) + fmul(p.z,im8);
//	r[3].z = fmul(p.x,im3) + fmul(p.y,im6) + fmul(p.z,im9);
//
//	r[4].x = 0;
//	r[4].y = 0;
//	r[4].z = 0;
//
//	// Compute grid coordinates of each point
//
//	int	i;
//	int	minx = 999,maxx = -999,minz = 999,maxz = -999;
//
//	for (i = 0; i < 5; i++) {
//		int	x,z;
//		// Divide out ground coordinates
//		x = r[i].x / (groundXZ * 256);
//		z = r[i].z / (groundXZ * 256);
//		// Get min/max
//		if (x < minx) minx = x;
//		if (z < minz) minz = z;
//		if (x > maxx) maxx = x;
//		if (z > maxz) maxz = z;
//	}
//
//	// Push coordinates a bit, we're dealing with cubes, not dots
//
//	minx -= 2;
//	maxx += 2;
//	minz -= 2;
//	maxz += 2;
//
//	minDrawX = minx;
//	minDrawZ = minz;
//	maxDrawX = maxx;
//	maxDrawZ = maxz;
//
//	// Make sure we draw our bounds only
//
//	int	x1,z1,x2,z2;
//
//	x1 = -groundVisX;
//	if (minDrawX > x1) x1 = minDrawX;
//
//	x2 = groundVisX;
//	if (maxDrawX < x2) x2 = maxDrawX;
//
//	z1 = -groundVisZ;
//	if (minDrawZ > z1) z1 = minDrawZ;
//
//	z2 = groundVisZ;
//	if (maxDrawZ < z2) z2 = maxDrawZ;
//
//	// Check each potentially visible square if water is visible
//
//	int	y1,y2,y3,y4;
//
//	for (z = z1; z <= z2; z++) {
//		for (x = x1; x <= x2; x++) {
//			y1 = groundArrayY0(z + zp,x + xp) * groundY;
//			y2 = groundArrayY0(z + zp,x + xp + 1) * groundY;
//			y3 = groundArrayY0(z + zp + 1,x + xp + 1) * groundY;
//			y4 = groundArrayY0(z + zp + 1,x + xp) * groundY;
//			if (y1 < waterHeight || y2 < waterHeight || y3 < waterHeight || y4 < waterHeight) {
//				// Rotate grid points to check if visible
//				vertexStruct	r;
//				p.x = (x + xp) * groundXZ * 256;
//				p.z = (z + zp) * groundXZ * 256;
//				p.y = waterHeight;
//				rotateIntoPointAbs(&r,&p);
//				if ((r.x2d & 0x80000000) == 0) {
//					return(1);
//				}
//				int	code = r.x2d & 0xff;
//				p.x = (x + xp + 1) * groundXZ * 256;
//				rotateIntoPointAbs(&r,&p);
//				if ((r.x2d & 0x80000000) == 0) {
//					return(1);
//				}
//				code &= r.x2d;
//				p.z = (z + zp + 1) * groundXZ * 256;
//				rotateIntoPointAbs(&r,&p);
//				if ((r.x2d & 0x80000000) == 0) {
//					return(1);
//				}
//				code &= r.x2d;
//				p.x = (x + xp) * groundXZ * 256;
//				rotateIntoPointAbs(&r,&p);
//				if ((r.x2d & 0x80000000) == 0) {
//					return(1);
//				}
//				code &= r.x2d;
//				if (code == 0) return(1);
//			}
//		}
//	}

	// No water was found

	return(1);

}

/////////////////////////////////////////////////////////////////////////////
//
// Object rendering code
//
/////////////////////////////////////////////////////////////////////////////

/*

	renderObject - Render an object, either mirrored or normal

*/

void	renderObject(const C3DModel *model, int flags /* = 0 */) {
	model->render();
}


/////////////////////////////////////////////////////////////////////////////
//
// Light code
//
/////////////////////////////////////////////////////////////////////////////

/*

	resetGroundLights - Reset ground light list

*/

static void	resetGroundLights() {
	g3D->resetDynamicLight();
}

/*

	createGroundLightList - Create list of active ground lights

*/

static void	createGroundLightList() {

	// Clear out previous list of lights from last frame

	resetGroundLights();

	// Let the environmental light class add lights to the list

	gEnvLight->addGroundLights();

}

/*

	CGround::addLight - Add light to the ground light list

*/

void	CGround::addLight(CVector *p,CVector *o,float falloff,float zoom,float r,float g,float b) {

	// Don't add any lights if they won't really show up

	if (gWeather->wouldLightsShowUp() != 2) return;

	// Trivial reject lights far away or invisible!!!

	STVertex	vlist[5];

	g3D->setOrigin(*p);
	g3D->instance(*o,vzero);
	g3D->rotatePoint(&vzero.x,&vlist[0]);
	CVector	pnt(falloff / zoom,falloff / zoom,falloff);
	g3D->rotatePoint(&pnt.x,&vlist[1]);
	pnt.x = -pnt.x;
	g3D->rotatePoint(&pnt.x,&vlist[2]);
	pnt.y = -pnt.y;
	g3D->rotatePoint(&pnt.x,&vlist[3]);
	pnt.x = -pnt.x;
	g3D->rotatePoint(&pnt.x,&vlist[4]);
	g3D->instanceRestore();

	// Check codes

	if ((vlist[0].code & vlist[1].code & vlist[2].code & vlist[3].code & vlist[4].code) != 0) {
		return;
	}

	// Check if too far away

	float	farZ = fGroundXZ * groundVisZ;
	if ((vlist[0].z > farZ) && (vlist[1].z > farZ) && (vlist[2].z > farZ) && (vlist[3].z > farZ) && (vlist[4].z > farZ)) {
		return;
	}

	// Add light to 3D system

	g3D->addDynamicLight(p,o,falloff,zoom,r,g,b);

}

/*

	CGround::processLights - Process the lights for this frame

*/

void	CGround::processLights() {

	// No lightning

	lightning = 0;

	// Check for night effects

	if (gWeather->wouldLightsShowUp()) {

		// Create list of ground lights

		createGroundLightList();

		// Always leave the ground lighting flag on, even if there
		// are no lights.   That way, the ground will be the right
		// color, and it won't be any speed hit.

		useGroundLights = 1;

		// Check for rain

		if (gWeather->getWeather() == WEATHER_RAIN) {

			lightning = (int)(4096.0 * gWeather->getLightning()) / 2;

		}

	} else {

		// No ground lighting

		useGroundLights = 0;

	}

}


/*

	CGround::overShadowTile - Check if point is over a shadow tile

*/

int	CGround::overShadowTile(CVector &p) {
	int	x,z;
	x = ((int)p.x) / 32;
	z = ((int)p.z) / 32;
	x = x & 0xff;
	z = z & 0xff;
	if (groundArrayShadowTexture(z,x) == NO_GROUND_SHADOW) {
		return(0);
	}
	return(1);
}

//static const unsigned short adaptTable[128] = {
//	0, // 0
//	1, // 1
//	2, // 2
//	3, // 3
//	4, // 4
//	5, // 5
//	6, // 6
//	7, // 7
//	8, // 8
//	9, // 9
//	10, // 10
//	11, // 11
//	12, // 12
//	13, // 13
//	14, // 14
//	15, // 15
//	16, // 16
//	17, // 17
//	18, // 18
//	19, // 19
//	20, // 20
//	21, // 21
//	22, // 22
//	23, // 23
//	24, // 24
//	25, // 25
//	26, // 26
//	27, // 27
//	28, // 28
//	29, // 29
//	30, // 30
//	31, // 31
//	32, // 32
//	33, // 33
//	34, // 34
//	35, // 35
//	36, // 36
//	40, // 37
//	47, // 38
//	54, // 39
//	63, // 40
//	74, // 41
//	85, // 42
//	98, // 43
//	113, // 44
//	129, // 45
//	147, // 46
//	168, // 47
//	191, // 48
//	216, // 49
//	244, // 50
//	274, // 51
//	308, // 52
//	346, // 53
//	387, // 54
//	432, // 55
//	481, // 56
//	535, // 57
//	594, // 58
//	658, // 59
//	728, // 60
//	804, // 61
//	887, // 62
//	976, // 63
//	1073, // 64
//	1177, // 65
//	1290, // 66
//	1412, // 67
//	1544, // 68
//	1685, // 69
//	1837, // 70
//	2000, // 71
//	2175, // 72
//	2363, // 73
//	2564, // 74
//	2779, // 75
//	3009, // 76
//	3255, // 77
//	3517, // 78
//	3796, // 79
//	4094, // 80
//	4411, // 81
//	4748, // 82
//	5106, // 83
//	5486, // 84
//	5890, // 85
//	6318, // 86
//	6772, // 87
//	7253, // 88
//	7762, // 89
//	8300, // 90
//	8869, // 91
//	9470, // 92
//	10105, // 93
//	10775, // 94
//	11481, // 95
//	12225, // 96
//	13010, // 97
//	13835, // 98
//	14704, // 99
//	15618, // 100
//	16579, // 101
//	17589, // 102
//	18649, // 103
//	19762, // 104
//	20930, // 105
//	22155, // 106
//	23439, // 107
//	24785, // 108
//	26194, // 109
//	27669, // 110
//	29213, // 111
//	30828, // 112
//	32517, // 113
//	34283, // 114
//	36127, // 115
//	38053, // 116
//	40065, // 117
//	42164, // 118
//	44353, // 119
//	46637, // 120
//	49018, // 121
//	51500, // 122
//	54085, // 123
//	56778, // 124
//	59581, // 125
//	62499, // 126
//	65535, // 127
//};
//
//static char deltaToCode(int q) {
//	if (q < 0) {
//		return -deltaToCode(-q);
//	}
//
//	int i;
//	for (i = 0 ; i < 127 ; ++i) {
//		if (adaptTable[i] == q) {
//			break;
//		}
//		if (adaptTable[i] > q) {
//			if (q - adaptTable[i-1] < adaptTable[i] - q) {
//				--i;
//			}
//			break;
//		}
//	}
//	return i;
//}
//
//static int codeToDelta(char code) {
//
//	if (code < 0) {
//		return -adaptTable[-code];
//	}
//
//	return adaptTable[code];
//}

/*

	CGround::save - Save lite version of level to a stream

*/

void	CGround::save(COutStream &f) {
	int	x,z;

	// Quantize altitude control points

	int	min = 0xffff;
	int	max = 0;
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			int	alt = groundArrayY0(z,x);
			if (alt < min) min = alt;
			if (alt > max) max = alt;
		}
	}

	// Save min and max to stream

	f.write(&min,sizeof(min));
	f.write(&max,sizeof(max));

	// Save altitude control points as bytes

	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
//			f.write(&groundArrayY0(z,x),sizeof(short));
			int	val = groundArrayY0(z,x);
			int	quant = 255 * (val - min) / (max - min);
			unsigned char	final = quant;
			f.write(&final,1);
		}
	}

//	unsigned short p = 0;
//
//	for (z = 0; z < maxGroundZ; z++) {
//		for (x = 0; x < maxGroundX; x++) {
//			unsigned short q = groundArrayY0(z,x);
//			unsigned short d = q - p;
//			f.putChar(d & 0xff);
//			p += d;
//		}
//	}
//
//	p = 0;
//	for (z = 0; z < maxGroundZ; z++) {
//		for (x = 0; x < maxGroundX; x++) {
//			unsigned short q = groundArrayY0(z,x);
//			unsigned short d = q - p;
//			f.putChar((d >> 8) & 0xff);
//			p += d;
//		}
//	}

//	// Write each row, adaptively compressed
//
//	for (z = 0; z < maxGroundZ; z++) {
//
//		// Write first value absolutely
//
//		unsigned short q = groundArrayY0(z,0);
//		FixBytes(q);
//		f.write(&q, sizeof(q));
//
//		// Write subsequent values as deltas from previous
//
//		for (x = 1 ; x < maxGroundX ; x++) {
//
//			// Compute delta
//
//			int	d = (int)groundArrayY0(z,x) - (int)q;
//
//			// Search table to compute code
//
//			char code = deltaToCode(d);
//
//			// output code
//
//			f.putChar(code);
//
//			// Compute what the decompressor will approximate
//
//			q = q + codeToDelta(code);
//		}
//	}

	// Save out which texture to use.  Save all the lo bytes,
	// then all the high bytes, since there will be a greater
	// level of byte-wise coherency

	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			unsigned short q = groundArrayTexture(z,x);
			f.putChar(q & 0xff);
		}
	}
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			unsigned short q = groundArrayTexture(z,x);
			f.putChar((q >> 8) & 0xff);
		}
	}

}


/*

	CGround::load - Load lite version of level from stream

*/

void	CGround::load(CInStream &f) {
	int	i,x,z;
	int	replaced;

	// Allocate temporary memory

	unsigned short	*rawData = (unsigned short*)malloc(maxGroundX * maxGroundZ * 2);
	if (rawData == 0) GTFO("CGround::load - Out of temp memory");

	// Read min max data

	int	min,max;
	f.read(&min,sizeof(min)); FixBytes(min);
	f.read(&max,sizeof(max)); FixBytes(max);

	// Load up altitude file

	f.read(rawData,maxGroundX * maxGroundZ);
	unsigned char	*ptr = (unsigned char*)rawData;
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			int	value;
			value = min + *ptr * (max - min) / 255;
			groundArrayY0(z,x) = value;
			ptr++;
		}
	}

//	// Read each row, adaptively compressed
//
//	for (z = 0; z < maxGroundZ; z++) {
//
//		// Write first value absolutely
//
//		unsigned short q;
//		f.read(&q, sizeof(q));
//		FixBytes(q);
//		groundArrayY0(z,0) = q;
//
//		// Read subsequent values as deltas from previous
//
//		for (x = 1 ; x < maxGroundX ; x++) {
//
//			// Read code
//
//			char code = f.getChar();
//
//			// Compute new value
//
//			q = q + codeToDelta(code);
//
//			// Store it out
//
//			groundArrayY0(z,x) = q;
//		}
//	}

	// Load up texture list

	char	listName[256];
	strcpy(listName,gSit->levelBaseName);
	strcat(listName,".tex");
	textureList->load(listName);

	// Load up texture file

	f.read(rawData,maxGroundX * maxGroundZ * 2);

	unsigned char *lo = (unsigned char *)rawData;
	unsigned char *hi = lo + maxGroundX * maxGroundZ;

	i = 0;
	replaced = 0;
	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			unsigned short index = (unsigned)*lo + ((unsigned)*hi << 8);
			++lo;
			++hi;
			FixBytes(index);
			// Mask off any rotation bits
			index &= 0xfff;
			// Make sure index is valid
			if (index >= textureList->getCount()) {
				// Set this texture to an obvious replacement
				static int pinkIndex = 0;
				#ifdef LEVEL_EDITOR
					// !KLUDGE! - @AB 12.3.99 - Find a cleaner solution for non-editor build
					if (replaced == 0) pinkIndex = textureList->addTextureSelection("pink.raw");
				#endif
				index = pinkIndex;
				replaced++;
			}
			groundArrayTexture(z,x) = index;
		}
	}
	if (replaced != 0) {
		gEd->error("%d invalid ground indices detected and replaced",replaced);
	}

	// No shadow textures

	for (z = 0; z < maxGroundZ; z++) {
		for (x = 0; x < maxGroundX; x++) {
			groundArrayShadowTexture(z,x) = NO_GROUND_SHADOW;
		}
	}

	// Free up temporary memory

	free(rawData);

	// Spline the whole track

	splineAll();

	// Invalidate the mesh cache

	memset(vertexCacheTag,0xff,sizeof(vertexCacheTag));

	// Make sure floating waterHeight gets updated

	fWaterHeight = (float)waterHeight / 256.0;

#ifndef WINCE

	// No raytrace data

	memset(rayData,0,sizeof(rayData));

#endif

//	// Fill in controlPointArray
//
//	for (z = 0; z < 256; z++) {
//		for (x = 0; x < 256; x++) {
//			controlPointArray[z][x] = (float)groundArray[z * 256 + x].y[0][0] * fGroundY;
//		}
//	}

}

#ifdef LEVEL_EDITOR

/*

	CGround::matchLevelTextures - Match up textures in ground array

*/

static int	matchList[MAX_TEXTURE_LIST];

void	CGround::matchLevelTextures(CTextureList *btl) {
	int	i;
	int	x,z;
	for (i = 0; i < gTextureList->getCount(); i++) {
		const char	*name = gTextureList->getName(i);
		matchList[i] = btl->getTextureListIndex(name);
		if (matchList[i] == -1) {
			GTFO("This level contains texture not from level : %s",name);
		}
	}
	for (z = 0; z < 256; z++) {
		for (x = 0; x < 256; x++) {
			int	t = groundArray[z * 256 + x].texture;
			groundArray[z * 256 + x].texture = matchList[t];
			groundArray[z * 256 + x].shadowTexture = NO_GROUND_SHADOW;
		}
	}
}

#endif // LEVEL_EDITOR

