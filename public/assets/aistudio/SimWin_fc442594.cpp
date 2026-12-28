
////////////////////////////////////////////////////////////////////////////
// simwin.cpp
//
// Purpose: Windows to tweak variables during the game execution.
//
// Copyright 1999-2000 Terminal Reality
//
// Programmed by: MB & JO
////////////////////////////////////////////////////////////////////////////

#include <assert.h>
#include <ctype.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "global.h"
#include "engine.h"
#include "simwin.h"
#include "sim.h"
#include "simobj.h"
#include "mtmfont.h"
#include "mouse.h"
#include "view.h"
#include "race.h"

#ifdef LEVEL_EDITOR

extern float cnrValue;
//extern float slipFactor;
extern vector repos;
extern float forcemag;
extern vector bodyaxis;
extern float criticalFConst;
//extern float restitution_cf;

//--------------------------------------------------------------------------
void toggleSimWindow()
{
	static CSimWindow window;
	static int once = 1;
	
	if (once)
	{
		window.setClientSize(300, 480);
		window.setLocation(0, 0);
		window.initialize();

		once = 0;
	}
	else
	{
		window.setVisible(!window.isVisible());
	}

	desktop.add(window);
}

//--------------------------------------------------------------------------
void toggleSim2Window()
{
	static CSim2Window window;
	static int once = 1;
	
	if (once)
	{
		window.setClientSize(300, 480);
		window.setLocation(0, 0);
		window.initialize();

		once = 0;
	}
	else
	{
		window.setVisible(!window.isVisible());
	}

	desktop.add(window);
}

////////////////////////////////////////////////////////////////////////////
//
// CTweakWindow
//
////////////////////////////////////////////////////////////////////////////

//--------------------------------------------------------------------------
void CTweakWindow::initialize()
{
	setTitle("Sim Variables");
	setBordered(0);
	setTitled(1);
	setMoveable(1);
	setResizeable(0);
	setTrapInScreen(0);
	setCloseButton(1);

	simpleInitialize();
}

//--------------------------------------------------------------------------
void CTweakWindow::addButton(CTextButton *incButton, CTextButton *decButton)
{
	incButton->setText("+");
	add(*incButton);
	
	decButton->setText("-");
	add(*decButton);
}

//--------------------------------------------------------------------------
void CTweakWindow::addButton(CTextButton *button)
{
	button->setText("--");
	add(*button);
}

//--------------------------------------------------------------------------
void CTweakWindow::addSlider(CSlider *slider, float min, float max, float value)
{
	slider->setMinimum(min);
	slider->setMaximum(max);
	slider->setValue(value);
	add(*slider);
}

//--------------------------------------------------------------------------
void CTweakWindow::paint()
{
	CWinder::paint();

	desktop.showMouse(1);

	yDisplay = 4 + startYOffset;

	setFont(gEPFont);

	simplePaint();

	//setColorBlack();
	//box();
}

//--------------------------------------------------------------------------
void CTweakWindow::drawLine(CSlider *slider, const char *label)
{
	int   offsetFromRight = 4;
	int   sliderWidth     = 100;
	int   sliderOffset    = 200;
	int   x               = 4;
	int   ySkip           = getTextHeight() + 2;
	float value           = 0;

	if (slider != NULL)
	{
		slider->setSize(sliderWidth, getTextHeight());
		slider->setLocation(xSize - sliderWidth - 1 - offsetFromRight, yDisplay);

		value = slider->getValue();

		setColorWhite();
		drawTextF(x, yDisplay + clientArea.getYLocation(), label);
		drawTextRF(slider->getXLocation() - offsetFromRight, yDisplay + clientArea.getYLocation(), "%9.4f", value);
	}

	yDisplay += ySkip;
}

//--------------------------------------------------------------------------
void CTweakWindow::drawLine(CTextButton *incButton, CTextButton *decButton, const char *label, float value)
{
	int offsetFromRight = 4;
	int buttonWidth     = 20;
	int buttonOffset    = 200;
	int x               = 4;
	int ySkip           = getTextHeight() + 2;

	setColorWhite();
	drawTextF(x, yDisplay + clientArea.getYLocation(), label);
	drawTextRF(xSize - buttonWidth * 2 - 8 - offsetFromRight, yDisplay + clientArea.getYLocation(), "%9.4f", value);

	if (incButton != NULL)
	{
		incButton->setSize(buttonWidth, getTextHeight());
		incButton->setLocation(xSize - buttonWidth * 2 - 1 - offsetFromRight, yDisplay);
	}

	if (decButton != NULL)
	{
		decButton->setSize(buttonWidth, getTextHeight());
		decButton->setLocation(xSize - buttonWidth - 1 - offsetFromRight, yDisplay);
	}

	yDisplay += ySkip;
}

//--------------------------------------------------------------------------
void CTweakWindow::drawLine(CTextButton *button, const char *label)
{
	int offsetFromRight = 4;
	int buttonWidth     = 20;
	int buttonOffset    = 200;
	int x               = 4;
	int ySkip           = getTextHeight() + 2;

	setColorWhite();
	drawTextF(x, yDisplay + clientArea.getYLocation(), label);

	if (button != NULL)
	{
		button->setSize(buttonWidth, getTextHeight());
		button->setLocation(xSize - buttonWidth * 2 - 1 - offsetFromRight, yDisplay);
	}

	yDisplay += ySkip;
}

//--------------------------------------------------------------------------
void CTweakWindow::drawLine(const char *label, float value)
{
	drawLine(NULL, NULL, label, value);
}

//--------------------------------------------------------------------------
void	CTweakWindow::drawLine(const char *label1, const char *label2)
{
	int offsetFromRight = 4;
	int buttonWidth     = 20;
	int buttonOffset    = 200;
	int x               = 4;
	int ySkip           = getTextHeight() + 2;

	setColorWhite();
	drawTextF(x, yDisplay + clientArea.getYLocation(), label1);
	drawTextRF(xSize - buttonWidth * 2 - 8 - offsetFromRight, yDisplay + clientArea.getYLocation(), "%s", label2);

	yDisplay += ySkip;
}

//--------------------------------------------------------------------------
void CTweakWindow::processMouseEvent(const CComponentMouseEvent &mouseEvent)
{
	CWinder::processMouseEvent(mouseEvent);

	if (mouseEvent.isLeftClicked())
	{
		simpleProcessMouseEvent(mouseEvent);
	}
}

//--------------------------------------------------------------------------
void CTweakWindow::checkEvent(const CComponentMouseEvent &mouseEvent, CTextButton *incButton, CTextButton *decButton, float &value, float change)
{
	if (incButton != NULL)
	{
		if (mouseEvent.isSource(*incButton))
		{
			value += change;
		}
	}

	if (decButton != NULL)
	{
		if (mouseEvent.isSource(*decButton))
		{
			value -= change;
		}
	}
}

//--------------------------------------------------------------------------
void CTweakWindow::checkEvent(const CComponentMouseEvent &mouseEvent, CSlider *slider, float &value)
{
	if (slider != NULL)
	{
		if (mouseEvent.isSource(*slider))
		{
			value = slider->getValue();
		}
	}
}

////////////////////////////////////////////////////////////////////////////
//
// CSimWindow
//
////////////////////////////////////////////////////////////////////////////

//--------------------------------------------------------------------------
void CSimWindow::simpleInitialize()
{
	// Buttons

	addButton(&incButton1, &decButton1);
	addButton(&incButton2, &decButton2);
	addButton(&incButton3, &decButton3);
	addButton(&incButton4, &decButton4);
//	addButton(&incButton5, &decButton5);
//	addButton(&incButton6, &decButton6);
//	addButton(&incButton7, &decButton7);
//	addButton(&incButton8, &decButton8);
//	addButton(&incButton9, &decButton9);
//	addButton(&incButton10, &decButton10);
//	addButton(&incButton11, &decButton11);
////	addButton(&incButton12, &decButton12);
//	addButton(&incButton13, &decButton13);
//	addButton(&incButton14, &decButton14);
//	addButton(&incButton15, &decButton15);
//	addButton(&incButton16, &decButton16);
////	addButton(&incButton17, &decButton17);
//	addButton(&incButton18, &decButton18);
////	addButton(&incButton19, &decButton19);
//	addButton(&incButton20, &decButton20);
////	addButton(&incButton21, &decButton21);
//	addButton(&incButton22, &decButton22);
//	addButton(&incButton23, &decButton23);
//	addButton(&incButton24, &decButton24);
//	addButton(&incButton25, &decButton25);
//	addButton(&incButton26, &decButton26);
//	addButton(&incButton27, &decButton27);
//	addButton(&incButton28, &decButton28);
////	addButton(&incButton29, &decButton29);
//	addButton(&incButton30, &decButton30);
}

//--------------------------------------------------------------------------
void CSimWindow::simplePaint()
{
	// Buttons

	drawLine(&incButton1, &decButton1, "cgoffset.y:", gMainView->vehicleCamera->cgoffset.y);
	drawLine(&incButton2, &decButton2, "faxle.maxcompr:", gMainView->vehicleCamera->faxle.maxcompr);
	drawLine(&incButton3, &decButton3, "raxle.maxcompr:", gMainView->vehicleCamera->raxle.maxcompr);
	drawLine("FR CG Effect:", (gMainView->vehicleCamera->faxle.rtire.bpos.y - gMainView->vehicleCamera->cgoffset.y));
	drawLine("FL CG Effect:", (gMainView->vehicleCamera->faxle.ltire.bpos.y - gMainView->vehicleCamera->cgoffset.y));
	drawLine("RR CG Effect:", (gMainView->vehicleCamera->raxle.rtire.bpos.y - gMainView->vehicleCamera->cgoffset.y));
	drawLine("RL CG Effect:", (gMainView->vehicleCamera->raxle.ltire.bpos.y - gMainView->vehicleCamera->cgoffset.y));
	drawLine("faxle.bpos.y:", gMainView->vehicleCamera->faxle.bpos.y);
	drawLine("raxle.bpos.y:", gMainView->vehicleCamera->raxle.bpos.y);
	drawLine("faxle.rtire.radius:", gMainView->vehicleCamera->faxle.rtire.radius);
	//drawLine(&incButton1, &decButton1, "cnrValue:", cnrValue);
	//drawLine(&incButton2, &decButton2, "slipFactor:", slipFactor);
//	drawLine("faxleTorque_pct:", gMainView->vehicleCamera->faxle.torque_pct);
//	drawLine("raxleTorque_pct:", gMainView->vehicleCamera->raxle.torque_pct);
//	drawLine("faxleSpring_rate:", gMainView->vehicleCamera->faxle.spring_rate);
//	drawLine("raxleSpring_rate:", gMainView->vehicleCamera->raxle.spring_rate);	
//	drawLine("faxleDamping_cf:", gMainView->vehicleCamera->faxle.damping_cf);
//	drawLine("raxleDamping_cf:", gMainView->vehicleCamera->raxle.damping_cf);
//	//drawLine(&incButton9, &decButton9, "CD:", gMainView->vehicleCamera->CD);
	//drawLine(&incButton10, &decButton10, "CL:", gMainView->vehicleCamera->CL);
	//drawLine(&incButton12, &decButton12, "steering_angle:", gMainView->vehicleCamera->faxle.steering_angle);
	//drawLine(&incButton13, &decButton13, "spring_arm:", gMainView->vehicleCamera->raxle.rtire.spring_arm);
	//drawLine(&incButton14, &decButton14, "xm_final_drive:", gMainView->vehicleCamera->xm.final_drive);
	//drawLine(&incButton15, &decButton15, "F Bias:", gMainView->vehicleCamera->faxle.axleBias);
	//drawLine(&incButton16, &decButton16, "R Bias:", gMainView->vehicleCamera->raxle.axleBias);
	//drawLine(&incButton17, &decButton17, "Slip Critical Force:", criticalFConst);
//	drawLine(&incButton18, &decButton18, "500 RPM:", gMainView->vehicleCamera->eng.torqueTable[0]);
//	drawLine(&incButton19, &decButton19, "1,000 RPM:", gMainView->vehicleCamera->eng.torqueTable[1]);
//	drawLine(&incButton20, &decButton20, "1,500 RPM:", gMainView->vehicleCamera->eng.torqueTable[2]);
//	drawLine(&incButton21, &decButton21, "2,000 RPM:", gMainView->vehicleCamera->eng.torqueTable[3]);
//	drawLine(&incButton22, &decButton22, "2,500 RPM:", gMainView->vehicleCamera->eng.torqueTable[4]);
//	drawLine(&incButton23, &decButton23, "3,000 RPM:", gMainView->vehicleCamera->eng.torqueTable[5]);
//	drawLine(&incButton24, &decButton24, "3,500 RPM:", gMainView->vehicleCamera->eng.torqueTable[6]);
//	drawLine(&incButton25, &decButton25, "4,000 RPM:", gMainView->vehicleCamera->eng.torqueTable[7]);
//	drawLine(&incButton26, &decButton26, "4,500 RPM:", gMainView->vehicleCamera->eng.torqueTable[8]);
//	drawLine(&incButton27, &decButton27, "5,000 RPM:", gMainView->vehicleCamera->eng.torqueTable[9]);
//	drawLine(&incButton28, &decButton28, "5,500 RPM:", gMainView->vehicleCamera->eng.torqueTable[10]);
//	drawLine(&incButton29, &decButton29, "6,000 RPM:", gMainView->vehicleCamera->eng.torqueTable[11]);
//	drawLine(&incButton30, &decButton30, "6,500 RPM:", gMainView->vehicleCamera->eng.torqueTable[12]);
	// Text

	//drawLine("Brake Balance:", gMainView->vehicleCamera->brakeBalance);	
	drawLine("F-L initCF:", gMainView->vehicleCamera->faxle.ltire.initCF);
//	drawLine("F-R initCF:", gMainView->vehicleCamera->faxle.rtire.initCF);
	drawLine("R-L initCF:", gMainView->vehicleCamera->raxle.ltire.initCF);
//	drawLine("R-R initCF:", gMainView->vehicleCamera->raxle.rtire.initCF);
//	drawLine("F-L origCF:", gMainView->vehicleCamera->faxle.ltire.origCF);
//	drawLine("F-R origCF:", gMainView->vehicleCamera->faxle.rtire.origCF);
//	drawLine("R-L origCF:", gMainView->vehicleCamera->raxle.ltire.origCF);
//	drawLine("R-R origCF:", gMainView->vehicleCamera->raxle.rtire.origCF);
//	drawLine("F-L CF:", gMainView->vehicleCamera->faxle.ltire.CF);
//	drawLine("F-R CF:", gMainView->vehicleCamera->faxle.rtire.CF);
//	drawLine("R-L CF:", gMainView->vehicleCamera->raxle.ltire.CF);
//	drawLine("R-R CF:", gMainView->vehicleCamera->raxle.rtire.CF);
//	drawLine("CD:", gMainView->vehicleCamera->CD);
//	drawLine("Skill_Level:", gMainView->vehicleCamera->skillLevel);
//	drawLine("F-L corneringCF:", gMainView->vehicleCamera->faxle.ltire.corneringCF);
//	drawLine("F-R corneringCF:", gMainView->vehicleCamera->faxle.rtire.corneringCF);
//	drawLine("R-L corneringCF:", gMainView->vehicleCamera->raxle.ltire.corneringCF);
//	drawLine("R-R corneringCF:", gMainView->vehicleCamera->raxle.rtire.corneringCF);
	drawLine("F-L compression:", gMainView->vehicleCamera->faxle.ltire.compression);
	drawLine("F-R compression:", gMainView->vehicleCamera->faxle.rtire.compression);
	drawLine("R-L compression:", gMainView->vehicleCamera->raxle.ltire.compression);
	drawLine("R-R compression:", gMainView->vehicleCamera->raxle.rtire.compression);
//	drawLine("faxle.rtire.static_bpos.y:", gMainView->vehicleCamera->faxle.rtire.static_bpos.y);
	drawLine("faxle.ltire.static_bpos.y:", gMainView->vehicleCamera->faxle.ltire.static_bpos.y);
//	drawLine("raxle.rtire.static_bpos.y:", gMainView->vehicleCamera->raxle.rtire.static_bpos.y);
	drawLine("raxle.ltire.static_bpos.y:", gMainView->vehicleCamera->raxle.ltire.static_bpos.y);
	drawLine("dry_weight:", gMainView->vehicleCamera->dry_weight);
	
//	drawLine("F-L Normal Force:", gMainView->vehicleCamera->faxle.ltire.bforce.y);
//	drawLine("F-R Normal Force:", gMainView->vehicleCamera->faxle.rtire.bforce.y);
//	drawLine("R-L Normal Force:", gMainView->vehicleCamera->raxle.ltire.bforce.y);
//	drawLine("R-R Normal Force:", gMainView->vehicleCamera->raxle.rtire.bforce.y);
//	drawLine("ebrakeFlag:", gMainView->vehicleCamera->ebrakeFlag);
//	drawLine("bvel:", vectormag(&gMainView->vehicleCamera->bvel));
//	drawLine("F-L slipRatio:", gMainView->vehicleCamera->faxle.ltire.slipRatio);
//	drawLine("F-R slipRatio:", gMainView->vehicleCamera->faxle.rtire.slipRatio);
//	drawLine("R-L slipRatio:", gMainView->vehicleCamera->raxle.ltire.slipRatio);
//	drawLine("R-R slipRatio:", gMainView->vehicleCamera->raxle.rtire.slipRatio);
	//drawLine("F-L CF:", gMainView->vehicleCamera->faxle.ltire.initCF);
	//drawLine("F-R CF:", gMainView->vehicleCamera->faxle.rtire.initCF);
	//drawLine("R-L CF:", gMainView->vehicleCamera->raxle.ltire.initCF);
	//drawLine("R-R CF:", gMainView->vehicleCamera->raxle.rtire.initCF);

}

//--------------------------------------------------------------------------
void CSimWindow::simpleProcessMouseEvent(const CComponentMouseEvent &mouseEvent)
{
	// Buttons

	checkEvent(mouseEvent, &incButton1, &decButton1, gMainView->vehicleCamera->cgoffset.y, 0.1);
	checkEvent(mouseEvent, &incButton2, &decButton2, gMainView->vehicleCamera->faxle.maxcompr, 0.1);
	checkEvent(mouseEvent, &incButton3, &decButton3, gMainView->vehicleCamera->raxle.maxcompr, 0.1);
//	checkEvent(mouseEvent, &incButton3, &decButton3, gMainView->vehicleCamera->faxle.torque_pct, 0.1);
//	checkEvent(mouseEvent, &incButton4, &decButton4, gMainView->vehicleCamera->raxle.torque_pct, 0.1);
//	checkEvent(mouseEvent, &incButton5, &decButton5, gMainView->vehicleCamera->faxle.spring_rate, 100.0);
//	checkEvent(mouseEvent, &incButton6, &decButton6, gMainView->vehicleCamera->raxle.spring_rate, 100.0);
//	checkEvent(mouseEvent, &incButton7, &decButton7, gMainView->vehicleCamera->faxle.damping_cf, 10.0);
//	checkEvent(mouseEvent, &incButton8, &decButton8, gMainView->vehicleCamera->raxle.damping_cf, 10.0);
//	checkEvent(mouseEvent, &incButton9, &decButton9, gMainView->vehicleCamera->CD, 0.01);
//	checkEvent(mouseEvent, &incButton10, &decButton10, gMainView->vehicleCamera->CL, 0.01);
//	checkEvent(mouseEvent, &incButton11, &decButton11, gMainView->vehicleCamera->cgoffset.z, 0.1);
//	checkEvent(mouseEvent, &incButton12, &decButton12, gMainView->vehicleCamera->steering_scaler, 0.01);
//	checkEvent(mouseEvent, &incButton13, &decButton13, gMainView->vehicleCamera->faxle.rtire.spring_arm, 0.1);
//	checkEvent(mouseEvent, &incButton13, &decButton13, gMainView->vehicleCamera->raxle.rtire.spring_arm, 0.1);
//	checkEvent(mouseEvent, &incButton14, &decButton14, gMainView->vehicleCamera->xm.final_drive, 0.1);
//	checkEvent(mouseEvent, &incButton15, &decButton15, gMainView->vehicleCamera->faxle.axleBias, 0.1);
//	checkEvent(mouseEvent, &incButton16, &decButton16, gMainView->vehicleCamera->raxle.axleBias, 0.1);
//	checkEvent(mouseEvent, &incButton17, &decButton17, criticalFConst, 100.0);
//	checkEvent(mouseEvent, &incButton18, &decButton18, gMainView->vehicleCamera->eng.torqueTable[0], 5);
//	checkEvent(mouseEvent, &incButton19, &decButton19, gMainView->vehicleCamera->eng.torqueTable[1], 5);
//	checkEvent(mouseEvent, &incButton20, &decButton20, gMainView->vehicleCamera->eng.torqueTable[2], 5);
//	checkEvent(mouseEvent, &incButton21, &decButton21, gMainView->vehicleCamera->eng.torqueTable[3], 5);
//	checkEvent(mouseEvent, &incButton22, &decButton22, gMainView->vehicleCamera->eng.torqueTable[4], 5);
//	checkEvent(mouseEvent, &incButton23, &decButton23, gMainView->vehicleCamera->eng.torqueTable[5], 5);
//	checkEvent(mouseEvent, &incButton24, &decButton24, gMainView->vehicleCamera->eng.torqueTable[6], 5);
//	checkEvent(mouseEvent, &incButton25, &decButton25, gMainView->vehicleCamera->eng.torqueTable[7], 5);
//	checkEvent(mouseEvent, &incButton26, &decButton26, gMainView->vehicleCamera->eng.torqueTable[8], 5);
//	checkEvent(mouseEvent, &incButton27, &decButton27, gMainView->vehicleCamera->eng.torqueTable[9], 5);
////	checkEvent(mouseEvent, &incButton28, &decButton28, gMainView->vehicleCamera->eng.torqueTable[10], 5);
//	checkEvent(mouseEvent, &incButton29, &decButton29, gMainView->vehicleCamera->eng.torqueTable[11], 5);
//	checkEvent(mouseEvent, &incButton30, &decButton30, gMainView->vehicleCamera->eng.torqueTable[12], 5);
}
	    
////////////////////////////////////////////////////////////////////////////
//
// CSim2Window
//
////////////////////////////////////////////////////////////////////////////

//--------------------------------------------------------------------------
void CSim2Window::simpleInitialize()
{
	for (int i = 0; i < BUTTON_COUNT; i++)
        {
                addButton(&incButton[i], &decButton[i]);
        }
}

//--------------------------------------------------------------------------
void CSim2Window::simplePaint()
{
	int i;

        setTitle("Kiu Sim Variables");

        CVehicle *v = gMainView->vehicleCamera;

	// Buttons

//        drawLine(&incButton[0], &decButton[0], "restitution", restitution_cf);

        // Labels

	char text[256];
	
        for (i = 0; i < gSit->vehicleCount; i++)
        {
                              
                v = &gSit->vehicleList[i];
                sprintf(text, "(%6.2f, %6.2f, %6.2f)", bodyaxis.x, bodyaxis.y, bodyaxis.z);
	        drawLine("Bodyaxis", text);
                sprintf(text, "(%6.2f, %6.2f, %6.2f)", repos.x, repos.y, repos.z);
	        drawLine("Repos", text);
                sprintf(text, "(%6.2f)", forcemag);
	        drawLine("Force Mag", text);
                sprintf(text, "(%6.2f, %6.2f, %6.2f)", v->crashforce.x, v->crashforce.y, v->crashforce.z);
	        drawLine("Crash Force", text);
                sprintf(text, "(%6.2f, %6.2f, %6.2f)", v->crashmom.x, v->crashmom.y, v->crashmom.z);
	        drawLine("Crash Moment", text);
                sprintf(text, "(%6.2f, %6.2f, %6.2f)", v->bvel.x, v->bvel.y, v->bvel.z);
	        drawLine("Body Velocity", text);
        }


}

//--------------------------------------------------------------------------
void CSim2Window::simpleProcessMouseEvent(const CComponentMouseEvent &mouseEvent)
{
        CVehicle *v = gMainView->vehicleCamera;

//        checkEvent(mouseEvent, &incButton[0], &decButton[0], restitution_cf, 0.1);
}

#endif // LEVEL_EDITOR
