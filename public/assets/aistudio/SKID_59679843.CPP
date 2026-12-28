/*

SKID.CPP - Control both real-time and track skid marks

Revision History:

04/03/97	MR	Initial version

*/

#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
#include <ctype.h>

#include "global.h"
#include "sim.h"
#include "skid.h"
#include "3d.h"
#include "2d.h"
#include "ground.h"
#include "mini3d.h"
#include "main.h"
#include "simobj.h"
#include "demo.h"

/////////////////////////////////////////////////////////////////////////////
//
// Global class definition
//
/////////////////////////////////////////////////////////////////////////////

CSkid	ourSkid;
CSkid	*gSkid = &ourSkid;

/////////////////////////////////////////////////////////////////////////////
//
// Externals
//
/////////////////////////////////////////////////////////////////////////////

extern int	tireTrackFlag;
extern int	deltaT;

/////////////////////////////////////////////////////////////////////////////
//
// Locals
//
/////////////////////////////////////////////////////////////////////////////

static int	vCount;
static SD3DLVertex	*vList;
static int	pCount;
static unsigned short	pList[MAX_SKID_QUAD * 2 * 3];

static textureStruct	treadTexture = {
	MRGL_TEXTURE,
	0,
	"TREAD.RAW"
};

static float	mat[16];

/////////////////////////////////////////////////////////////////////////////
//
// WinCE support code in assembly
//
/////////////////////////////////////////////////////////////////////////////

#ifdef WINCE
extern "C" void __asm(const char *,...);

static float	fogMax;

static void	loadMatrix() {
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

static void	codeMe(float *vx,unsigned char *code) {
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
		"fmov.s	@r5,fr3\n"
		"fcmp/gt fr3,fr2\n"
		"bf/s	skip6\n"
		"mov	#0x20,r4\n"
		"or	r4,r7\n"
		"skip6:\n"
		"mov.b	r7,@r6\n",
		vx,&fogMax,code
	);
}

static void	rotateZ(float *vx,float *z) {
	__asm(
		"fmov.s	@r4+,fr0\n"
		"fmov.s	@r4+,fr1\n"
		"fmov.s	@r4+,fr2\n"
		"fldi1	fr3\n"
		"ftrv	xmtrx,fv0\n"
		"fmov.s	fr2,@r5\n",
		vx,z
	);
}

#endif // WINCE

/////////////////////////////////////////////////////////////////////////////
//
// CSkid class
//
/////////////////////////////////////////////////////////////////////////////

void	CSkid::init() {
	vList = (SD3DLVertex*)g3D->alloc32(MAX_SKID_QUAD * 4);
}

void	CSkid::kill() {
	g3D->free32(vList);
	vList = 0;
}

void	CSkid::render() {
	int	i,j;

	// Make sure skid marks are turned on

	if (tireTrackFlag == 0) return;

	// Setup 3D context

	g3D->setTextureClamp(0,0);
	g3D->texture(&treadTexture);
 	g3D->enableBlend();
	g3D->setOrigin(vzero);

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

	fogMax = g3D->getFogMax();

#endif // WINCE

	// Run through list and render

	for (i = 0; i < gSit->vehicleCount; i++) {
		//!TEST! Do rear tires only
		for (j = 2; j < 4; j++) {
			skidList[i][j].render();
		}
	}

	// Restore 3D context

	g3D->disableBlend();

}

void	CSkid::reset() {
	int	i,j;
	for (i = 0; i < gSit->vehicleCount; i++) {
		for (j = 0; j < 4; j++) {
			skidList[i][j].reset();
		}
	}
}

void	CSkid::add(CVehicle *v,tire *t,CVector *p) {

	// Make sure skid marks are turned on

	if (tireTrackFlag == 0) return;
	
	// Find tire number

	int	tn = -1;
	if (t == &v->faxle.rtire) tn = 0;
	if (t == &v->faxle.ltire) tn = 1;
	if (t == &v->raxle.rtire) tn = 2;
	if (t == &v->raxle.ltire) tn = 3;
	if (tn == -1) GTFO("CSkid::add - Bad tire number");

	//!TEST! Only add rear tires

	if (tn == 0) return;
	if (tn == 1) return;

	// Add it

	if (t->terrainType & CAN_LEAVE_TRACKS) {
		skidList[v->number][tn].trackTire(v,p,t->on_gnd,tn);
	} else {
		skidList[v->number][tn].trackTire(v,p,0,tn);
	}

}

void	CSkid::cache() {
	g3D->texture(&treadTexture);
}

void	CSkid::process(float dt) {
	int	i;
	for (i = 0; i < gSit->vehicleCount; i++) {
		CVehicle *v = &gSit->vehicleList[i];
		tire *t = &v->raxle.rtire;
		gSkid->add(v,t,&t->dirtorigin[0]);
		t = &v->raxle.ltire;
		gSkid->add(v,t,&t->dirtorigin[0]);
	}
}


/////////////////////////////////////////////////////////////////////////////
//
// CSkidList class
//
/////////////////////////////////////////////////////////////////////////////

void	CSkidList::reset() {
	lastGround = 0;
	next = 0;
	wrapped = 0;
}

void	CSkidList::trackTire(CVehicle *v,CVector *p,int onGnd,int tireNum) {

	// Check if on ground now, and not before

	if (onGnd && !lastGround) {
		// Save start point of track
		startPoint = *p;
		lastQuad = 0;
	}

	// Check if on ground before and on ground now

	if (onGnd && lastGround) {
		// Check distance from start point
		float	dist = (startPoint - *p).length();
		if (dist > 16.0F) {
			// Too big, restart
			lastGround = 0;
		} else {
			float	dcmp = 1.0F;
			if (v->bvel.z > 20.0F) {
				dcmp = 4.0F;
			}
			// Make mark
			float	w = v->faxle.rtire.width;
			if (v->bvel.z < 0.0F) {
				w = -1.0F * v->faxle.rtire.width;
			}
			// Interpolate in direction of vehicle to next frame
			// tire position
			CVector	p1 = *p;

			if (playDemoFlag != 0) {
				float	dt = (float)::deltaT / 65536.0F;
				p1 += v->dirmatrix.xformB2I(v->bvel) * dt;
			}

			if (dist > dcmp) {
				lastQuad = addSkid(&startPoint,&p1,lastQuad,w,tireNum,dcmp,1);
				startPoint = *p;
			} else {
				addSkid(&startPoint,&p1,lastQuad,w,tireNum,dcmp,0);
			}

		}
	}

	// Check if was on ground and not now

	if (!onGnd && lastGround) {
	}

	// Record last settings

	lastGround = onGnd;

}

SSkidQuad	*CSkidList::addSkid(CVector *start,CVector *end,SSkidQuad *last,float width,int tireNum,float lnth,int perm) {

	// Get pointer to skid quad

	SSkidQuad *q;
	if (perm != 0) {
		q = &quadList[next];
		next++;
		if (next >= MAX_SKID_QUAD) {
			next = 0;
			wrapped = 1;
		}
	} else {
		q = &danglingMark;
	}

	// Save length

	q->lnth = lnth;

	// Find unit vector in direction of start and end

	CVector	u1 = *end - *start;
	u1.normalize();

	// Find heading of this vector

	float	a = atan2(u1.z,u1.x) + pi / 2.0F;

	// Find 90 degrees to the right

	float	s,c;
	sinCos(&s,&c,a);

	// Save off end points

	if (tireNum & 1) {
		if (width > 0.0F) {
			q->p3.x = end->x - c * width;
			q->p3.z = end->z - s * width;
			q->p4.x = end->x;
			q->p4.z = end->z;
		} else {
			q->p3.x = end->x;
			q->p3.z = end->z;
			q->p4.x = end->x - c * width;
			q->p4.z = end->z - s * width;
		}
	} else {
		if (width > 0.0F) {
			q->p3.x = end->x;
			q->p3.z = end->z;
			q->p4.x = end->x + c * width;
			q->p4.z = end->z + s * width;
		} else {
			q->p3.x = end->x + c * width;
			q->p3.z = end->z + s * width;
			q->p4.x = end->x;
			q->p4.z = end->z;
		}
	}

	// Bias slightly above ground

	q->p3.y = gGround->fgroundHeight(q->p3) + 0.1F;
	q->p4.y = gGround->fgroundHeight(q->p4) + 0.1F;

	// Check if we have a last point

	if (last == 0) {

		// No end point, use start point

		if (tireNum & 1) {
			if (width > 0.0F) {
				q->p1.x = start->x - c * width;
				q->p1.z = start->z - s * width;
				q->p2.x = start->x;
				q->p2.z = start->z;
			} else {
				q->p1.x = start->x;
				q->p1.z = start->z;
				q->p2.x = start->x - c * width;
				q->p2.z = start->z - s * width;
			}
		} else {
			if (width > 0.0F) {
				q->p1.x = start->x;
				q->p1.z = start->z;
				q->p2.x = start->x + c * width;
				q->p2.z = start->z + s * width;
			} else {
				q->p1.x = start->x + c * width;
				q->p1.z = start->z + s * width;
				q->p2.x = start->x;
				q->p2.z = start->z;
			}
		}

		// Bias slightly above ground

		q->p1.y = gGround->fgroundHeight(q->p1) + 0.1F;
		q->p2.y = gGround->fgroundHeight(q->p2) + 0.1F;

	} else {

		// Use end of last point to continue track

		q->p1 = last->p3;
		q->p2 = last->p4;

	}

	// Return it

	return(q);

}

void	CSkidList::render() {
	int	start,end;
	if (wrapped == 0) {
		start = 0;
		end = next;
	} else {
		start = next + 1;
		if (start >= MAX_SKID_QUAD) start = 0;
		end = next;
	}
	vCount = 0;
	pCount = 0;

#ifdef WINCE

	// Load up GTE on Dreamcast

	loadMatrix();

#endif

	unsigned int	op = 0;
	if (!wrapped) {
		op = 255;
	}
	int	lastMark = 0;
	while (lastMark == 0) {
		unsigned char	code;
		SSkidQuad *q = &quadList[start];

		if (start == end) {
			q = &danglingMark;
			lastMark = 1;
		}

		// Increase opacity with age

		op += 16;
		if (op > 255) op = 255;

		// Code points quickly and see if onscreen

		#ifdef WINCE
		unsigned char	code2;
		codeMe(&q->p1.x,&code);
		codeMe(&q->p2.x,&code2);
		code &= code2;
		codeMe(&q->p3.x,&code2);
		code &= code2;
		codeMe(&q->p4.x,&code2);
		code &= code2;
		#else
		code = g3D->returnCode(&q->p1.x);
		code &= g3D->returnCode(&q->p2.x);
		code &= g3D->returnCode(&q->p3.x);
		code &= g3D->returnCode(&q->p4.x);
		#endif

		// If onscreen, add polygon to list

		if (code == 0) {
			SD3DLVertex *v = &vList[vCount];
			unsigned int	opac = 0xffffff | ((op >> 1) << 24);

			v->x = q->p1.x;
			v->y = q->p1.y;
			v->z = q->p1.z;
			v->reserved = 0;
			v->bgra = opac;
			v->spec = 0;
			v->u = 1.0F;
			v->v = q->lnth;
			v++;

			v->x = q->p2.x;
			v->y = q->p2.y;
			v->z = q->p2.z;
			v->reserved = 0;
			v->bgra = opac;
			v->spec = 0;
			v->u = 0.0F;
			v->v = q->lnth;
			v++;

			v->x = q->p3.x;
			v->y = q->p3.y;
			v->z = q->p3.z;
			v->reserved = 0;
			v->bgra = opac;
			v->spec = 0;
			v->u = 1.0F;
			v->v = 0.0F;
			v++;

			v->x = q->p4.x;
			v->y = q->p4.y;
			v->z = q->p4.z;
			v->reserved = 0;
			v->bgra = opac;
			v->spec = 0;
			v->u = 0.0F;
			v->v = 0.0F;

			unsigned short	*p = &pList[pCount];
			p[0] = vCount + 0;
			p[1] = vCount + 1;
			p[2] = vCount + 3;
			p[3] = vCount + 0;
			p[4] = vCount + 3;
			p[5] = vCount + 2;

			vCount += 4;
			pCount += 6;

		}

noRender:

		// Next mark, please

		start++;
		if (start >= MAX_SKID_QUAD) start = 0;

	}
	if ((pCount == 0) || (vCount == 0)) return;
	pCount /= 3;
	g3D->polyList(vList,vCount,pList,pCount);

}



